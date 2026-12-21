package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.Assignment;

import java.math.BigDecimal;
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

    /**
     * Computes the final score for a graded submission under this policy.
     *
     * @param rawScore   the instructor-awarded raw score (non-null, >= 0)
     * @param late       whether the submission was marked late
     * @param assignment the target assignment
     * @return final score scaled to 2 decimal places using {@link java.math.RoundingMode#HALF_UP}
     */
    BigDecimal calculateFinalScore(BigDecimal rawScore, boolean late, Assignment assignment);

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
