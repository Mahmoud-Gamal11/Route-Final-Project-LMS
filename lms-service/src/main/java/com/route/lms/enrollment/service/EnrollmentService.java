package com.route.lms.enrollment.service;

import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.common.response.PagedResponse;
import com.route.lms.enrollment.dto.CohortRosterItemResponse;
import com.route.lms.enrollment.dto.EnrollmentResponse;
import com.route.lms.enrollment.dto.MyEnrollmentResponse;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.progress.repository.LessonProgressRepository;
import com.route.lms.progress.service.LessonProgressService;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import jakarta.persistence.OptimisticLockException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class EnrollmentService {

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;

    private final EnrollmentTransactionService enrollmentTransactionService;
    private final EnrollmentRepository enrollmentRepository;
    private final CohortRepository cohortRepository;
    private final UserRepository userRepository;
    private final LessonProgressRepository lessonProgressRepository;
    private final LessonRepository lessonRepository;

    /**
     * Non-transactional outer enrollment facade. Delegates each attempt to
     * {@link EnrollmentTransactionService#enrollOnce} so that on an optimistic-locking
     * conflict, at most ONE retry executes in a completely fresh transaction.
     */
    public EnrollmentResponse enroll(Long cohortId, String studentEmail) {
        try {
            return enrollmentTransactionService.enrollOnce(cohortId, studentEmail);
        } catch (ObjectOptimisticLockingFailureException | OptimisticLockException firstConflict) {
            log.warn("Optimistic lock conflict on enrollment attempt 1 for cohortId={}; retrying once in fresh transaction", cohortId);
            try {
                return enrollmentTransactionService.enrollOnce(cohortId, studentEmail);
            } catch (ObjectOptimisticLockingFailureException | OptimisticLockException secondConflict) {
                log.warn("Optimistic lock conflict persisted on enrollment retry for cohortId={}", cohortId);
                throw new ConflictException(
                        "COHORT_FULL",
                        "Cohort capacity changed concurrently; no seat could be reserved"
                );
            }
        }
    }

    @Transactional
    public EnrollmentResponse withdraw(Long enrollmentId, String studentEmail) {
        Enrollment enrollment = enrollmentRepository.findByIdWithStudentAndCohort(enrollmentId)
                .orElseThrow(() -> new ResourceNotFoundException("ENROLLMENT_NOT_FOUND", "Enrollment not found"));
        User currentUser = loadUserByEmail(studentEmail);

        if (!enrollment.getStudent().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("You do not have permission to withdraw this enrollment");
        }

        if (enrollment.getCohort().getStatus() == CohortStatus.COMPLETED) {
            throw new ConflictException("COHORT_ALREADY_COMPLETED", "Cannot withdraw from a completed cohort");
        }

        enrollment.setStatus(EnrollmentStatus.WITHDRAWN);
        Enrollment saved = enrollmentRepository.save(enrollment);
        log.info("Withdrew enrollment id={} for studentId={}", saved.getId(), currentUser.getId());
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<MyEnrollmentResponse> getMyEnrollments(String studentEmail) {
        User student = loadUserByEmail(studentEmail);
        List<Enrollment> enrollments = enrollmentRepository
                .findByStudentIdWithCohortAndCourseOrderByEnrolledAtDesc(student.getId());
        if (enrollments.isEmpty()) {
            return List.of();
        }

        List<Long> enrollmentIds = enrollments.stream().map(Enrollment::getId).toList();
        Set<Long> courseIds = enrollments.stream()
                .map(e -> e.getCohort().getCourse().getId())
                .collect(Collectors.toSet());

        Map<Long, Long> completedByEnrollment = toCountMap(
                lessonProgressRepository.countCompletedByEnrollmentIds(enrollmentIds)
        );
        Map<Long, Long> totalLessonsByCourse = toCountMap(
                lessonRepository.countByCourseIds(courseIds)
        );

        return enrollments.stream()
                .map(e -> {
                    Long courseId = e.getCohort().getCourse().getId();
                    long completed = completedByEnrollment.getOrDefault(e.getId(), 0L);
                    long total = totalLessonsByCourse.getOrDefault(courseId, 0L);
                    int progress = LessonProgressService.calculateProgressPercentage(completed, total);
                    return new MyEnrollmentResponse(
                            e.getId(),
                            e.getCohort().getId(),
                            e.getCohort().getName(),
                            courseId,
                            e.getCohort().getCourse().getTitle(),
                            e.getStatus(),
                            e.getEnrolledAt(),
                            progress
                    );
                })
                .toList();
    }

    private Map<Long, Long> toCountMap(List<Object[]> rows) {
        Map<Long, Long> map = new HashMap<>();
        if (rows == null) {
            return map;
        }
        for (Object[] row : rows) {
            Long key = ((Number) row[0]).longValue();
            Long count = ((Number) row[1]).longValue();
            map.put(key, count);
        }
        return map;
    }

    @Transactional(readOnly = true)
    public PagedResponse<CohortRosterItemResponse> getCohortRoster(
            Long cohortId,
            int page,
            int size,
            String userEmail
    ) {
        Cohort cohort = cohortRepository.findByIdWithCourseAndInstructor(cohortId)
                .orElseThrow(() -> new ResourceNotFoundException("COHORT_NOT_FOUND", "Cohort not found"));
        User currentUser = loadUserByEmail(userEmail);

        if (currentUser.getRole() != Role.ADMIN
                && !cohort.getCourse().getInstructor().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("You do not have permission to view this cohort roster");
        }

        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        Pageable pageable = PageRequest.of(safePage, safeSize);

        Page<CohortRosterItemResponse> roster = enrollmentRepository.findByCohortIdWithStudent(cohortId, pageable)
                .map(e -> new CohortRosterItemResponse(
                        e.getStudent().getId(),
                        e.getStudent().getFullName(),
                        e.getStudent().getEmail(),
                        e.getStatus(),
                        e.getEnrolledAt()
                ));
        return PagedResponse.from(roster);
    }

    private User loadUserByEmail(String email) {
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        return userRepository.findByEmail(normalized)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated user not found"));
    }

    private EnrollmentResponse toResponse(Enrollment e) {
        return new EnrollmentResponse(
                e.getId(),
                e.getStudent().getId(),
                e.getCohort().getId(),
                e.getCohort().getName(),
                e.getCohort().getCourse().getTitle(),
                e.getStatus(),
                e.getEnrolledAt()
        );
    }
}
