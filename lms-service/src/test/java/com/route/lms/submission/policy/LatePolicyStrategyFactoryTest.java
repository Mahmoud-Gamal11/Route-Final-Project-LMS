package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.LatePolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LatePolicyStrategyFactoryTest {

    private RejectLateStrategy rejectLateStrategy;
    private FixedPenaltyStrategy fixedPenaltyStrategy;
    private LatePolicyStrategyFactory factory;

    @BeforeEach
    void setUp() {
        rejectLateStrategy = new RejectLateStrategy();
        fixedPenaltyStrategy = new FixedPenaltyStrategy();
        factory = new LatePolicyStrategyFactory(rejectLateStrategy, fixedPenaltyStrategy);
    }

    @Test
    void rejectLatePolicySelectsRejectLateStrategy() {
        LatePolicyStrategy selected = factory.getStrategy(LatePolicy.REJECT_LATE);

        assertThat(selected).isSameAs(rejectLateStrategy);
    }

    @Test
    void fixedPenaltyPolicySelectsFixedPenaltyStrategy() {
        LatePolicyStrategy selected = factory.getStrategy(LatePolicy.FIXED_PENALTY);

        assertThat(selected).isSameAs(fixedPenaltyStrategy);
    }

    @Test
    void nullPolicyThrowsIllegalArgumentException() {
        assertThatThrownBy(() -> factory.getStrategy(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
