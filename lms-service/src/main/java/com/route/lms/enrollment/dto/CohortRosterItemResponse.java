package com.route.lms.enrollment.dto;

import com.route.lms.enrollment.entity.EnrollmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "Cohort roster student entry without sensitive credentials")
public record CohortRosterItemResponse(
        Long studentId,
        String fullName,
        String email,
        EnrollmentStatus enrollmentStatus,
        LocalDateTime enrolledAt
) {
}
