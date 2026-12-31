package com.route.lms.submission.service;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.common.exception.BusinessRuleException;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.submission.dto.CreateSubmissionRequest;
import com.route.lms.submission.dto.GradeSubmissionRequest;
import com.route.lms.submission.dto.SubmissionResponse;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;
import com.route.lms.submission.event.SubmissionGraded;
import com.route.lms.submission.policy.LatePolicyStrategy;
import com.route.lms.submission.policy.LatePolicyStrategyFactory;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubmissionService {

    private static final String UNIQUE_SUBMISSION_CONSTRAINT = "uq_submissions_assign_student";

    private final SubmissionRepository submissionRepository;
    private final AssignmentRepository assignmentRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;
    private final LatePolicyStrategyFactory latePolicyStrategyFactory;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Transactional
    public SubmissionResponse submit(
            Long assignmentId,
            CreateSubmissionRequest request,
            String studentEmail
    ) {
        if (request == null || request.content() == null || request.content().isBlank()) {
            throw new IllegalArgumentException("Submission content must not be blank");
        }

        Assignment assignment = assignmentRepository.findByIdWithCohortAndCourse(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("ASSIGNMENT_NOT_FOUND", "Assignment not found"));

        User student = loadUserByEmail(studentEmail);
        if (student.getRole() != Role.STUDENT) {
            throw new AccessDeniedException("Only STUDENT users can submit assignments");
        }

        Long cohortId = assignment.getCohort().getId();
        boolean hasActiveEnrollment = enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(
                student.getId(), cohortId, EnrollmentStatus.ACTIVE
        );
        if (!hasActiveEnrollment) {
            throw new AccessDeniedException("ACTIVE_ENROLLMENT_REQUIRED");
        }

        if (submissionRepository.existsByAssignmentIdAndStudentId(assignmentId, student.getId())) {
            throw new ConflictException("DUPLICATE_SUBMISSION", "Student has already submitted this assignment");
        }

        LocalDateTime submittedAt = LocalDateTime.now(clock);
        LatePolicyStrategy strategy = latePolicyStrategyFactory.getStrategy(assignment.getLatePolicy());
        boolean isLate = strategy.evaluate(assignment, submittedAt);

        Submission submission = new Submission();
        submission.setAssignment(assignment);
        submission.setStudent(student);
        submission.setContent(request.content());
        submission.setSubmittedAt(submittedAt);
        submission.setLate(isLate);
        submission.setStatus(SubmissionStatus.SUBMITTED);

        Submission saved;
        try {
            saved = submissionRepository.saveAndFlush(submission);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateSubmissionConstraintViolation(ex)) {
                throw new ConflictException("DUPLICATE_SUBMISSION", "Student has already submitted this assignment");
            }
            throw ex;
        }

        log.info("Created submission id={} for assignmentId={} by studentId={} (late={})",
                saved.getId(), assignment.getId(), student.getId(), saved.getLate());

        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public SubmissionResponse getSubmission(Long submissionId, String userEmail) {
        Submission submission = submissionRepository.findByIdWithDetails(submissionId)
                .orElseThrow(() -> new ResourceNotFoundException("SUBMISSION_NOT_FOUND", "Submission not found"));

        User currentUser = loadUserByEmail(userEmail);

        if (!canViewSubmission(submission, currentUser)) {
            throw new ResourceNotFoundException("SUBMISSION_NOT_FOUND", "Submission not found");
        }

        return toResponse(submission);
    }

    @Transactional
    public SubmissionResponse gradeSubmission(
            Long submissionId,
            GradeSubmissionRequest request,
            String instructorEmail
    ) {
        Submission submission = submissionRepository.findByIdWithDetails(submissionId)
                .orElseThrow(() -> new ResourceNotFoundException("SUBMISSION_NOT_FOUND", "Submission not found"));

        User currentUser = loadUserByEmail(instructorEmail);
        if (currentUser.getRole() != Role.INSTRUCTOR) {
            throw new AccessDeniedException("Only an INSTRUCTOR can grade submissions");
        }

        User courseInstructor = resolveCourseInstructor(submission);
        if (courseInstructor == null || !courseInstructor.getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Only the owning course instructor can grade this submission");
        }

        if (submission.getAssignment() != null
                && submission.getAssignment().getCohort() != null
                && submission.getAssignment().getCohort().getStatus() == CohortStatus.COMPLETED) {
            throw new ConflictException(
                    "COHORT_ALREADY_COMPLETED",
                    "Submissions cannot be graded or regraded after the cohort is completed"
            );
        }

        if (request == null || request.score() == null || request.score().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_SCORE", "Score must be non-null and greater than or equal to 0");
        }

        Assignment assignment = submission.getAssignment();
        BigDecimal maxScore = BigDecimal.valueOf(assignment.getMaxScore());
        if (request.score().compareTo(maxScore) > 0) {
            throw new BusinessRuleException("SCORE_EXCEEDS_MAX", "Score cannot exceed assignment maximum score");
        }

        LatePolicyStrategy strategy = latePolicyStrategyFactory.getStrategy(assignment.getLatePolicy());
        BigDecimal normalizedScore = request.score().setScale(2, RoundingMode.HALF_UP);
        BigDecimal finalScore = strategy.calculateFinalScore(
                normalizedScore,
                Boolean.TRUE.equals(submission.getLate()),
                assignment
        );

        submission.setScore(normalizedScore);
        submission.setFinalScore(finalScore);
        submission.setFeedback(request.feedback());
        submission.setStatus(SubmissionStatus.GRADED);

        Submission saved = submissionRepository.saveAndFlush(submission);

        eventPublisher.publishEvent(new SubmissionGraded(
                saved.getId(),
                saved.getStudent().getId(),
                assignment.getId(),
                assignment.getTitle(),
                saved.getFinalScore()
        ));

        log.info("Graded submission id={} for assignmentId={} (finalScore={})",
                saved.getId(), assignment.getId(), saved.getFinalScore());

        return toResponse(saved);
    }

    private User resolveCourseInstructor(Submission submission) {
        return submission.getAssignment() != null
                && submission.getAssignment().getCohort() != null
                && submission.getAssignment().getCohort().getCourse() != null
                ? submission.getAssignment().getCohort().getCourse().getInstructor()
                : null;
    }

    private boolean canViewSubmission(Submission submission, User currentUser) {
        if (currentUser.getRole() == Role.ADMIN) {
            return true;
        }
        if (submission.getStudent() != null && submission.getStudent().getId().equals(currentUser.getId())) {
            return true;
        }
        User courseInstructor = submission.getAssignment() != null
                && submission.getAssignment().getCohort() != null
                && submission.getAssignment().getCohort().getCourse() != null
                ? submission.getAssignment().getCohort().getCourse().getInstructor()
                : null;
        return courseInstructor != null && courseInstructor.getId().equals(currentUser.getId());
    }

    private boolean isDuplicateSubmissionConstraintViolation(DataIntegrityViolationException ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof ConstraintViolationException cve) {
                String constraintName = cve.getConstraintName();
                if (constraintName != null && !constraintName.isBlank()) {
                    return constraintName.toLowerCase(Locale.ROOT).contains(UNIQUE_SUBMISSION_CONSTRAINT);
                }
            }
            if (current instanceof SQLException sqlEx) {
                String sqlState = sqlEx.getSQLState();
                int errorCode = sqlEx.getErrorCode();
                String message = sqlEx.getMessage();
                boolean isUniqueViolationCode = errorCode == 1 || "23505".equals(sqlState);
                if (isUniqueViolationCode
                        && message != null
                        && message.toLowerCase(Locale.ROOT).contains(UNIQUE_SUBMISSION_CONSTRAINT)) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    private User loadUserByEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new ResourceNotFoundException("USER_NOT_FOUND", "Authenticated user not found");
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        return userRepository.findByEmail(normalized)
                .orElseThrow(() -> new ResourceNotFoundException("USER_NOT_FOUND", "Authenticated user not found"));
    }

    private SubmissionResponse toResponse(Submission submission) {
        return new SubmissionResponse(
                submission.getId(),
                submission.getAssignment().getId(),
                submission.getAssignment().getTitle(),
                submission.getStudent().getId(),
                submission.getStudent().getFullName(),
                submission.getContent(),
                submission.getSubmittedAt(),
                Boolean.TRUE.equals(submission.getLate()),
                submission.getScore(),
                submission.getFinalScore(),
                submission.getFeedback(),
                submission.getStatus()
        );
    }
}
