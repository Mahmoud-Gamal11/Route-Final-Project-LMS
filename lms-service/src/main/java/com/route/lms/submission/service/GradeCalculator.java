package com.route.lms.submission.service;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Pure, deterministic cohort grade calculator.
 *
 * <p>Formula: {@code (sum(student finalScores) / sum(all cohort assignment maxScores)) * 100},
 * computed using {@link BigDecimal} with scale 2 and {@link RoundingMode#HALF_UP}.
 *
 * <p>Missing submissions and unreviewed submissions ({@code status != GRADED} or
 * {@code finalScore == null}) contribute {@code 0} to the numerator while their
 * assignment's {@code maxScore} remains in the denominator.
 */
public class GradeCalculator {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal ZERO_GRADE = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    public BigDecimal calculateFinalGrade(
            Long studentId,
            List<Assignment> cohortAssignments,
            List<Submission> submissions
    ) {
        if (studentId == null) {
            throw new IllegalArgumentException("Student ID must not be null");
        }
        if (cohortAssignments == null) {
            throw new IllegalArgumentException("Cohort assignments must not be null");
        }
        if (submissions == null) {
            throw new IllegalArgumentException("Submissions must not be null");
        }
        if (cohortAssignments.isEmpty()) {
            return ZERO_GRADE;
        }

        Map<Long, Assignment> assignmentsById = cohortAssignments.stream()
                .peek(this::validateAssignment)
                .collect(Collectors.toMap(
                        Assignment::getId,
                        Function.identity(),
                        (a, b) -> {
                            throw new IllegalArgumentException("Duplicate assignment ID: " + a.getId());
                        }
                ));

        BigDecimal totalMaxScore = cohortAssignments.stream()
                .map(a -> BigDecimal.valueOf(a.getMaxScore()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (totalMaxScore.compareTo(BigDecimal.ZERO) == 0) {
            return ZERO_GRADE;
        }

        Map<Long, BigDecimal> gradedScoresByAssignment = submissions.stream()
                .filter(Objects::nonNull)
                .filter(s -> s.getStudent() != null && studentId.equals(s.getStudent().getId()))
                .filter(s -> s.getAssignment() != null && assignmentsById.containsKey(s.getAssignment().getId()))
                .filter(s -> s.getStatus() == SubmissionStatus.GRADED && s.getFinalScore() != null)
                .peek(s -> validateFinalScore(s, assignmentsById.get(s.getAssignment().getId())))
                .collect(Collectors.toMap(
                        s -> s.getAssignment().getId(),
                        Submission::getFinalScore,
                        (first, second) -> {
                            throw new IllegalArgumentException("Duplicate graded submission for assignment");
                        }
                ));

        BigDecimal totalFinalScore = cohortAssignments.stream()
                .map(a -> gradedScoresByAssignment.getOrDefault(a.getId(), BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return totalFinalScore
                .multiply(ONE_HUNDRED)
                .divide(totalMaxScore, 2, RoundingMode.HALF_UP);
    }

    private void validateAssignment(Assignment assignment) {
        if (assignment == null) {
            throw new IllegalArgumentException("Assignment must not be null");
        }
        if (assignment.getId() == null) {
            throw new IllegalArgumentException("Assignment ID must not be null");
        }
        if (assignment.getMaxScore() == null || assignment.getMaxScore() <= 0) {
            throw new IllegalArgumentException("Assignment maxScore must be greater than 0");
        }
    }

    private void validateFinalScore(Submission submission, Assignment assignment) {
        BigDecimal finalScore = submission.getFinalScore();
        if (finalScore.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Submission finalScore must not be negative");
        }
        BigDecimal maxScore = BigDecimal.valueOf(assignment.getMaxScore());
        if (finalScore.compareTo(maxScore) > 0) {
            throw new IllegalArgumentException("Submission finalScore cannot exceed assignment maxScore");
        }
    }
}
