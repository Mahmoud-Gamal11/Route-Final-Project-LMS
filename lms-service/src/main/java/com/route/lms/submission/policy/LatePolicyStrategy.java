package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.Assignment;

import java.time.LocalDateTime;

/**
 * Strategy contract for evaluating late submission policies.
 */
public interface LatePolicyStrategy {

    /**
     * Validates whether a submission at {@code submittedAt} is permitted under this policy,
     * and returns {@code true} if the submission is late, {@code false} if on time.
     *
     * @param assignment  the target assignment (must have a non-null {@code dueAt})
     * @param submittedAt the submission timestamp
     * @return {@code true} when late, {@code false} when on time
     */
    boolean evaluate(Assignment assignment, LocalDateTime submittedAt);

    default boolean isLate(Assignment assignment, LocalDateTime submittedAt) {
        if (assignment == null || assignment.getDueAt() == null) {
            throw new IllegalArgumentException("Assignment and dueAt must not be null");
        }
        if (submittedAt == null) {
            throw new IllegalArgumentException("submittedAt must not be null");
        }
        return submittedAt.isAfter(assignment.getDueAt());
    }
}
