package com.route.lms.cohort.dto;

import com.route.lms.cohort.entity.CohortStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Admin request to transition a cohort status")
public record UpdateCohortStatusRequest(
        @NotNull(message = "Status is required")
        CohortStatus status
) {
}
