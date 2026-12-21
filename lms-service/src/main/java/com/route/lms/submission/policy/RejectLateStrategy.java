package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.common.exception.BusinessRuleException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

@Component("rejectLate")
public class RejectLateStrategy implements LatePolicyStrategy {

    @Override
    public boolean evaluate(Assignment assignment, LocalDateTime submittedAt) {
        if (isLate(assignment, submittedAt)) {
            throw new BusinessRuleException("DEADLINE_PASSED", "Assignment deadline has passed");
        }
        return false;
    }

    @Override
    public BigDecimal calculateFinalScore(BigDecimal rawScore, boolean late, Assignment assignment) {
        if (rawScore == null) {
            throw new IllegalArgumentException("Raw score must not be null");
        }
        return rawScore.setScale(2, RoundingMode.HALF_UP);
    }
}
