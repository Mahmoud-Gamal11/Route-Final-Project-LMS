package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.Assignment;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

@Component("fixedPenalty")
public class FixedPenaltyStrategy implements LatePolicyStrategy {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    @Override
    public boolean evaluate(Assignment assignment, LocalDateTime submittedAt) {
        return isLate(assignment, submittedAt);
    }

    @Override
    public BigDecimal calculateFinalScore(BigDecimal rawScore, boolean late, Assignment assignment) {
        if (rawScore == null) {
            throw new IllegalArgumentException("Raw score must not be null");
        }
        if (!late) {
            return rawScore.setScale(2, RoundingMode.HALF_UP);
        }
        int penaltyPercent = assignment != null && assignment.getPenaltyPercent() != null
                ? assignment.getPenaltyPercent()
                : 0;
        BigDecimal multiplier = BigDecimal.valueOf(100L - penaltyPercent);
        return rawScore.multiply(multiplier).divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP);
    }
}
