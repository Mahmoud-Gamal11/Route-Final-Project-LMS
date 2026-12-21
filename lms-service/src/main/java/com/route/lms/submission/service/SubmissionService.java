package com.route.lms.submission.service;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.submission.dto.CreateSubmissionRequest;
import com.route.lms.submission.dto.SubmissionResponse;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;
import com.route.lms.submission.policy.LatePolicyStrategy;
import com.route.lms.submission.policy.LatePolicyStrategyFactory;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubmissionService {

    private final SubmissionRepository submissionRepository;
    private final AssignmentRepository assignmentRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;
    private final LatePolicyStrategyFactory latePolicyStrategyFactory;
    private final Clock clock;

    @Transactional
    public SubmissionResponse submit(
            Long assignmentId,
            CreateSubmissionRequest request,
            String studentEmail
    ) {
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
        submission.setContent(request.content().trim());
        submission.setSubmittedAt(submittedAt);
        submission.setLate(isLate);
        submission.setStatus(SubmissionStatus.SUBMITTED);

        Submission saved;
        try {
            saved = submissionRepository.saveAndFlush(submission);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("DUPLICATE_SUBMISSION", "Student has already submitted this assignment");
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
