package com.route.lms.submission.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Request payload for a student to submit an assignment")
public record CreateSubmissionRequest(
        @NotBlank(message = "Submission content is required")
        String content
) {
}
