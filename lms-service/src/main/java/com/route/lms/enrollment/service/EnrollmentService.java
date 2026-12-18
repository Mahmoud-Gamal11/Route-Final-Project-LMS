package com.route.lms.enrollment.service;

import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.BusinessRuleException;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.common.response.PagedResponse;
import com.route.lms.course.entity.Course;
import com.route.lms.enrollment.dto.CohortRosterItemResponse;
import com.route.lms.enrollment.dto.EnrollmentResponse;
import com.route.lms.enrollment.dto.MyEnrollmentResponse;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.event.EnrollmentConfirmed;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.progress.repository.LessonProgressRepository;
import com.route.lms.progress.service.LessonProgressService;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class EnrollmentService {

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;

    private final EnrollmentRepository enrollmentRepository;
    private final CohortRepository cohortRepository;
    private final UserRepository userRepository;
    private final LessonProgressRepository lessonProgressRepository;
    private final LessonRepository lessonRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public EnrollmentResponse enroll(Long cohortId, String studentEmail) {
        Cohort cohort = cohortRepository.findByIdWithCourseAndInstructor(cohortId)
                .orElseThrow(() -> new ResourceNotFoundException("COHORT_NOT_FOUND", "Cohort not found"));
        User student = loadUserByEmail(studentEmail);

        // Rule 1: Cohort must be OPEN
        if (cohort.getStatus() != CohortStatus.OPEN) {
            throw new ConflictException("COHORT_NOT_OPEN", "Cohort is not open for enrollment");
        }

        // Rule 2: Student must not already have a non-withdrawn enrollment in this cohort
        Optional<Enrollment> existing = enrollmentRepository.findByStudentIdAndCohortId(student.getId(), cohortId);
        if (existing.isPresent() && existing.get().getStatus() != EnrollmentStatus.WITHDRAWN) {
            throw new ConflictException("ALREADY_ENROLLED", "Student is already enrolled in this cohort");
        }

        // Rule 3: If course has a prerequisite, student must have PASSED a cohort of that prerequisite course
        Course prerequisite = cohort.getCourse().getPrerequisite();
        if (prerequisite != null && !enrollmentRepository.existsByStudentIdAndCohortCourseIdAndStatus(
                student.getId(), prerequisite.getId(), EnrollmentStatus.PASSED)) {
            throw new BusinessRuleException("PREREQUISITE_NOT_MET", "Prerequisite course has not been passed");
        }

        // Rule 4: Active enrollments must be less than cohort capacity
        long activeCount = enrollmentRepository.countByCohortIdAndStatus(cohortId, EnrollmentStatus.ACTIVE);
        if (activeCount >= cohort.getCapacity()) {
            throw new ConflictException("COHORT_FULL", "Cohort has reached maximum capacity");
        }

        Enrollment enrollment = existing.orElseGet(Enrollment::new);
        enrollment.setStudent(student);
        enrollment.setCohort(cohort);
        enrollment.setStatus(EnrollmentStatus.ACTIVE);
        enrollment.setEnrolledAt(LocalDateTime.now());

        Enrollment saved;
        try {
            saved = enrollmentRepository.saveAndFlush(enrollment);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("ALREADY_ENROLLED", "Student is already enrolled in this cohort");
        }

        eventPublisher.publishEvent(new EnrollmentConfirmed(
                saved.getId(),
                student.getId(),
                student.getFullName(),
                student.getEmail(),
                cohort.getId(),
                cohort.getName(),
                cohort.getCourse().getTitle()
        ));

        return toResponse(saved);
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
