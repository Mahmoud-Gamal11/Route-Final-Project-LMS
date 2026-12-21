package com.route.lms.assignment.service;

import com.route.lms.assignment.dto.AssignmentResponse;
import com.route.lms.assignment.dto.CreateAssignmentRequest;
import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class AssignmentService {

    public static final long MAX_ORACLE_NUMBER_10 = 9_999_999_999L;

    private final AssignmentRepository assignmentRepository;
    private final CohortRepository cohortRepository;
    private final UserRepository userRepository;

    @Transactional
    public AssignmentResponse createAssignment(
            Long cohortId,
            CreateAssignmentRequest request,
            String userEmail
    ) {
        Cohort cohort = cohortRepository.findByIdWithCourseAndInstructor(cohortId)
                .orElseThrow(() -> new ResourceNotFoundException("COHORT_NOT_FOUND", "Cohort not found"));

        User currentUser = loadUserByEmail(userEmail);

        if (currentUser.getRole() != Role.INSTRUCTOR) {
            throw new AccessDeniedException("Only an INSTRUCTOR can create assignments");
        }

        User courseInstructor = cohort.getCourse() != null ? cohort.getCourse().getInstructor() : null;
        if (courseInstructor == null || !courseInstructor.getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Only the owning course instructor can create assignments for this cohort");
        }

        validateRequest(request);

        Assignment assignment = new Assignment();
        assignment.setCohort(cohort);
        assignment.setTitle(request.title().trim());
        assignment.setDescription(request.description().trim());
        assignment.setMaxScore(request.maxScore());
        assignment.setDueAt(request.dueAt());
        assignment.setLatePolicy(request.latePolicy());
        assignment.setPenaltyPercent(request.penaltyPercent());

        Assignment saved = assignmentRepository.save(assignment);
        log.info("Created assignment id={} for cohortId={} with latePolicy={}",
                saved.getId(), cohort.getId(), saved.getLatePolicy());

        return toResponse(saved);
    }

    private void validateRequest(CreateAssignmentRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Assignment request must not be null");
        }
        if (request.title() == null || request.title().isBlank() || request.title().length() > 200) {
            throw new IllegalArgumentException("Assignment title must be non-blank and at most 200 characters");
        }
        if (request.description() == null || request.description().isBlank()) {
            throw new IllegalArgumentException("Assignment description must not be blank");
        }
        if (request.maxScore() == null || request.maxScore() < 1 || request.maxScore() > MAX_ORACLE_NUMBER_10) {
            throw new IllegalArgumentException(
                    "Assignment maxScore must be between 1 and " + MAX_ORACLE_NUMBER_10
            );
        }
        if (request.dueAt() == null) {
            throw new IllegalArgumentException("Assignment dueAt must not be null");
        }
        if (request.latePolicy() == null) {
            throw new IllegalArgumentException("Assignment latePolicy must not be null");
        }
        if (request.latePolicy() == LatePolicy.FIXED_PENALTY) {
            if (request.penaltyPercent() == null
                    || request.penaltyPercent() < 0
                    || request.penaltyPercent() > 50) {
                throw new IllegalArgumentException("Penalty percent must be between 0 and 50 for FIXED_PENALTY");
            }
        } else if (request.latePolicy() == LatePolicy.REJECT_LATE) {
            if (request.penaltyPercent() != null) {
                throw new IllegalArgumentException("Penalty percent must be null for REJECT_LATE");
            }
        }
    }

    private User loadUserByEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new ResourceNotFoundException("USER_NOT_FOUND", "Authenticated user not found");
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        return userRepository.findByEmail(normalized)
                .orElseThrow(() -> new ResourceNotFoundException("USER_NOT_FOUND", "Authenticated user not found"));
    }

    private AssignmentResponse toResponse(Assignment assignment) {
        return new AssignmentResponse(
                assignment.getId(),
                assignment.getCohort().getId(),
                assignment.getTitle(),
                assignment.getDescription(),
                assignment.getMaxScore(),
                assignment.getDueAt(),
                assignment.getLatePolicy(),
                assignment.getPenaltyPercent()
        );
    }
}
