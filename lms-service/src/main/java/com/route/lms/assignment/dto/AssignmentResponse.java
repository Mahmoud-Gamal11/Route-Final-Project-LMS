package com.route.lms.assignment.dto;

import com.route.lms.assignment.entity.LatePolicy;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "Assignment response DTO")
public record AssignmentResponse(
        Long id,
        Long cohortId,
        String title,
        String description,
        Integer maxScore,
        LocalDateTime dueAt,
        LatePolicy latePolicy,
        Integer penaltyPercent
) {
}
