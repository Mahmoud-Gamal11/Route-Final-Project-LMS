package com.route.lms.cohort.dto;

import com.route.lms.enrollment.entity.EnrollmentStatus;

import java.math.BigDecimal;

public record LeaderboardEntryResponse(
        int rank,
        Long studentId,
        String studentName,
        BigDecimal finalGrade,
        EnrollmentStatus status
) {
}
