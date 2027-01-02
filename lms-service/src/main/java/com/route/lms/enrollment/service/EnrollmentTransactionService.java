package com.route.lms.enrollment.service;

import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.BusinessRuleException;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.course.entity.Course;
import com.route.lms.enrollment.dto.EnrollmentResponse;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.event.EnrollmentConfirmed;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

/**
 * Single transactional enrollment attempt enforcing optimistic last-seat locking
 * on {@link Cohort} via {@link LockModeType#OPTIMISTIC_FORCE_INCREMENT}.
 * <p>
 * Invoked through its Spring proxy by the non-transactional {@link EnrollmentService}
 * facade so that optimistic-lock retries always execute in a brand-new transaction.
 */
@Service
@RequiredArgsConstructor
public class EnrollmentTransactionService {

    private static final String DUPLICATE_ENROLLMENT_CONSTRAINT = "uq_enrollments_student_cohort";

    private final EnrollmentRepository enrollmentRepository;
    private final CohortRepository cohortRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public EnrollmentResponse enrollOnce(Long cohortId, String studentEmail) {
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

        // Force an optimistic version increment on the managed Cohort within this transaction
        // so concurrent enrollments targeting the same Cohort version conflict at flush/commit.
        entityManager.lock(cohort, LockModeType.OPTIMISTIC_FORCE_INCREMENT);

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
            if (isDuplicateEnrollmentConstraintViolation(ex)) {
                throw new ConflictException("ALREADY_ENROLLED", "Student is already enrolled in this cohort", ex);
            }
            throw ex;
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

        return new EnrollmentResponse(
                saved.getId(),
                saved.getStudent().getId(),
                saved.getCohort().getId(),
                saved.getCohort().getName(),
                saved.getCohort().getCourse().getTitle(),
                saved.getStatus(),
                saved.getEnrolledAt()
        );
    }

    private boolean isDuplicateEnrollmentConstraintViolation(DataIntegrityViolationException ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof ConstraintViolationException cve) {
                String constraintName = cve.getConstraintName();
                if (constraintName != null && matchesDuplicateEnrollmentConstraint(constraintName)) {
                    return true;
                }
            }
            if (current instanceof SQLException sqlEx) {
                int errorCode = sqlEx.getErrorCode();
                String sqlState = sqlEx.getSQLState();
                String message = sqlEx.getMessage();
                boolean isUniqueViolationCode = errorCode == 1 || "23505".equals(sqlState);
                if (isUniqueViolationCode && message != null && matchesDuplicateEnrollmentConstraint(message)) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    private boolean matchesDuplicateEnrollmentConstraint(String value) {
        return value.toLowerCase(Locale.ROOT).contains(DUPLICATE_ENROLLMENT_CONSTRAINT);
    }

    private User loadUserByEmail(String email) {
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        return userRepository.findByEmail(normalized)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated user not found"));
    }
}
