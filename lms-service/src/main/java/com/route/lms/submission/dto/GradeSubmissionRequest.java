package com.route.lms.submission.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

@Schema(description = "Instructor request to grade a student's assignment submission")
public record GradeSubmissionRequest(
        @NotNull(message = "Score is required")
        @DecimalMin(value = "0.00", message = "Score must be greater than or equal to 0")
        BigDecimal score,

        String feedback
) {
}
