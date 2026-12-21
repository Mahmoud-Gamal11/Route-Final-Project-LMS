package com.route.lms.assignment.dto;

import com.route.lms.assignment.entity.LatePolicy;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

@Schema(description = "Request payload to create a new assignment for a cohort")
public record CreateAssignmentRequest(
        @NotBlank(message = "Assignment title is required")
        @Size(max = 200, message = "Assignment title must not exceed 200 characters")
        String title,

        @NotBlank(message = "Assignment description is required")
        String description,

        @Schema(description = "Maximum possible score for the assignment", format = "int64", minimum = "1", maximum = "9999999999")
        @NotNull(message = "Max score is required")
        @Min(value = 1, message = "Max score must be greater than 0")
        @Max(value = 9_999_999_999L, message = "Max score must not exceed 9999999999")
        Long maxScore,

        @NotNull(message = "Due date is required")
        LocalDateTime dueAt,

        @NotNull(message = "Late policy is required")
        LatePolicy latePolicy,

        @Min(value = 0, message = "Penalty percent must be between 0 and 50")
        @Max(value = 50, message = "Penalty percent must be between 0 and 50")
        Integer penaltyPercent
) {
    @AssertTrue(message = "Penalty percent is required (0-50) for FIXED_PENALTY and must be null for REJECT_LATE")
    public boolean isPenaltyPercentValidForPolicy() {
        if (latePolicy == null) {
            return true;
        }
        return switch (latePolicy) {
            case FIXED_PENALTY -> penaltyPercent != null && penaltyPercent >= 0 && penaltyPercent <= 50;
            case REJECT_LATE -> penaltyPercent == null;
        };
    }
}
