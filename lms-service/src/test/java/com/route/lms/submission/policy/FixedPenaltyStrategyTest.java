package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class FixedPenaltyStrategyTest {

    private static final LocalDateTime DUE_AT = LocalDateTime.of(2027, 2, 15, 23, 59, 0);

    private FixedPenaltyStrategy strategy;
    private Assignment assignment;

    @BeforeEach
    void setUp() {
        strategy = new FixedPenaltyStrategy();
        assignment = new Assignment();
        assignment.setId(1L);
        assignment.setDueAt(DUE_AT);
        assignment.setLatePolicy(LatePolicy.FIXED_PENALTY);
        assignment.setPenaltyPercent(10);
    }

    @Test
    void onTimeSubmissionIsAcceptedAndMarkedNotLate() {
        boolean late = strategy.evaluate(assignment, DUE_AT.minusHours(2));

        assertThat(late).isFalse();
    }

    @Test
    void submissionExactlyAtDueAtBoundaryIsAcceptedAndMarkedNotLate() {
        boolean late = strategy.evaluate(assignment, DUE_AT);

        assertThat(late).isFalse();
    }

    @Test
    void lateSubmissionIsAcceptedAndMarkedLate() {
        boolean late = strategy.evaluate(assignment, DUE_AT.plusSeconds(1));

        assertThat(late).isTrue();
    }

    @Test
    void onTimeSubmissionReceivesFullScoreWithNoPenalty() {
        BigDecimal finalScore = strategy.calculateFinalScore(new BigDecimal("95"), false, assignment);

        assertThat(finalScore).isEqualByComparingTo("95.00");
        assertThat(finalScore.scale()).isEqualTo(2);
    }

    @Test
    void lateSubmissionAppliesZeroTenAndFiftyPercentPenaltiesWithHalfUpRounding() {
        assignment.setPenaltyPercent(0);
        assertThat(strategy.calculateFinalScore(new BigDecimal("80.00"), true, assignment))
                .isEqualByComparingTo("80.00");

        assignment.setPenaltyPercent(10);
        assertThat(strategy.calculateFinalScore(new BigDecimal("80.00"), true, assignment))
                .isEqualByComparingTo("72.00");

        assignment.setPenaltyPercent(50);
        assertThat(strategy.calculateFinalScore(new BigDecimal("80.00"), true, assignment))
                .isEqualByComparingTo("40.00");

        // 33.35 * (100 - 15) / 100 = 28.3475 -> 28.35 under HALF_UP
        assignment.setPenaltyPercent(15);
        BigDecimal rounded = strategy.calculateFinalScore(new BigDecimal("33.35"), true, assignment);
        assertThat(rounded).isEqualByComparingTo("28.35");
        assertThat(rounded.scale()).isEqualTo(2);
    }

    @Test
    void lateSubmissionHandlesLargeOracleNumber10ScoreWithoutOverflow() {
        assignment.setMaxScore(9_999_999_999L);
        assignment.setPenaltyPercent(10);

        BigDecimal finalScore = strategy.calculateFinalScore(new BigDecimal("9999999999.00"), true, assignment);

        assertThat(finalScore).isEqualByComparingTo("8999999999.10");
        assertThat(finalScore.scale()).isEqualTo(2);
    }
}
