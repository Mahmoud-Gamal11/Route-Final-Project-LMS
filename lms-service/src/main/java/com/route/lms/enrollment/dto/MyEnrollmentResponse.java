package com.route.lms.enrollment.dto;

import com.route.lms.enrollment.entity.EnrollmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "Student enrollment summary item")
public record MyEnrollmentResponse(
        Long enrollmentId,
        Long cohortId,
        String cohortName,
        Long courseId,
        String courseTitle,
        EnrollmentStatus enrollmentStatus,
        LocalDateTime enrolledAt,
        @Schema(description = "Percentage of completed course lessons (0-100)")
        int progressPercentage
) {
}
