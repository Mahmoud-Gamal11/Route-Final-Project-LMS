package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
}
