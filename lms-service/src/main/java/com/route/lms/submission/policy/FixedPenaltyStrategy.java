package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.Assignment;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component("fixedPenalty")
public class FixedPenaltyStrategy implements LatePolicyStrategy {

    @Override
    public boolean evaluate(Assignment assignment, LocalDateTime submittedAt) {
        return isLate(assignment, submittedAt);
    }
}
