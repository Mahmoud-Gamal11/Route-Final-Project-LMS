package com.route.lms.cohort.dto;

import com.route.lms.cohort.entity.CohortStatus;

public record CohortClosureResponse(
        Long cohortId,
        String cohortName,
        CohortStatus status,
        int processedEnrollments,
        int passedCount,
        int failedCount,
        int certificatesIssued
) {
}
