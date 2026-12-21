package com.route.lms.submission.dto;

import com.route.lms.submission.entity.SubmissionStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Schema(description = "Submission response DTO")
public record SubmissionResponse(
        Long id,
        Long assignmentId,
        String assignmentTitle,
        Long studentId,
        String studentName,
        String content,
        LocalDateTime submittedAt,
        boolean late,
        BigDecimal score,
        BigDecimal finalScore,
        String feedback,
        SubmissionStatus status
) {
}
