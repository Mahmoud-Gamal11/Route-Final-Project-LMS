package com.route.lms.report.dto;

import java.math.BigDecimal;

public record CohortReportResponse(
        Long cohortId,
        String courseTitle,
        String cohortName,
        long enrolledCount,
        long passedCount,
        BigDecimal averageFinalGrade
) {
}
