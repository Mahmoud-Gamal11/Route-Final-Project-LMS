package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.LatePolicy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Component
public class LatePolicyStrategyFactory {

    private final LatePolicyStrategy rejectLateStrategy;
    private final LatePolicyStrategy fixedPenaltyStrategy;

    public LatePolicyStrategyFactory(
            @Qualifier("rejectLate") LatePolicyStrategy rejectLateStrategy,
            @Qualifier("fixedPenalty") LatePolicyStrategy fixedPenaltyStrategy
    ) {
        this.rejectLateStrategy = rejectLateStrategy;
        this.fixedPenaltyStrategy = fixedPenaltyStrategy;
    }

    public LatePolicyStrategy getStrategy(LatePolicy policy) {
        if (policy == null) {
            throw new IllegalArgumentException("Late policy must not be null");
        }
        return switch (policy) {
            case REJECT_LATE -> rejectLateStrategy;
            case FIXED_PENALTY -> fixedPenaltyStrategy;
        };
    }
}
