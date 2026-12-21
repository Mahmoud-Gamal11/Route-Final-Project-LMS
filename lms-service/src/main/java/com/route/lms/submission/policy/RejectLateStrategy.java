package com.route.lms.submission.policy;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.common.exception.BusinessRuleException;
import org.springframework.stereotype.Component;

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
}
