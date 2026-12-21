package com.route.lms.submission.event;

import java.math.BigDecimal;

public record SubmissionGraded(
        Long submissionId,
        Long studentId,
        Long assignmentId,
        String assignmentTitle,
        BigDecimal finalScore
) {
}
