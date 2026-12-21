package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import com.route.lms.common.exception.BusinessRuleException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RejectLateStrategyTest {

    private static final LocalDateTime DUE_AT = LocalDateTime.of(2027, 2, 15, 23, 59, 0);

    private RejectLateStrategy strategy;
    private Assignment assignment;

    @BeforeEach
    void setUp() {
        strategy = new RejectLateStrategy();
        assignment = new Assignment();
        assignment.setId(1L);
        assignment.setDueAt(DUE_AT);
        assignment.setLatePolicy(LatePolicy.REJECT_LATE);
    }

    @Test
    void onTimeSubmissionIsAcceptedAndMarkedNotLate() {
        boolean late = strategy.evaluate(assignment, DUE_AT.minusMinutes(1));

        assertThat(late).isFalse();
    }

    @Test
    void submissionExactlyAtDueAtBoundaryIsAcceptedAndMarkedNotLate() {
        boolean late = strategy.evaluate(assignment, DUE_AT);

        assertThat(late).isFalse();
    }

    @Test
    void lateSubmissionIsRejectedWithDeadlinePassedBusinessRuleException() {
        assertThatThrownBy(() -> strategy.evaluate(assignment, DUE_AT.plusSeconds(1)))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(ex -> {
                    BusinessRuleException bre = (BusinessRuleException) ex;
                    assertThat(bre.getCode()).isEqualTo("DEADLINE_PASSED");
                });
    }

    @Test
    void calculateFinalScoreReturnsExactScoreScaledToTwo() {
        BigDecimal finalScore = strategy.calculateFinalScore(new BigDecimal("87.5"), false, assignment);

        assertThat(finalScore).isEqualByComparingTo("87.50");
        assertThat(finalScore.scale()).isEqualTo(2);
    }
}
