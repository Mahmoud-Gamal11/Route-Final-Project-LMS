package com.route.lms.enrollment.dto;

import com.route.lms.enrollment.entity.EnrollmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "Enrollment response DTO")
public record EnrollmentResponse(
        Long id,
        Long studentId,
        Long cohortId,
        String cohortName,
        String courseTitle,
        EnrollmentStatus status,
        LocalDateTime enrolledAt
) {
}
