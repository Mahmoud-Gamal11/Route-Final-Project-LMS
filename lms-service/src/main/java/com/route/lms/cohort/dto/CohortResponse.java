package com.route.lms.cohort.dto;

import com.route.lms.cohort.entity.CohortStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;

@Schema(description = "Cohort response DTO")
public record CohortResponse(
        Long id,
        Long courseId,
        String courseTitle,
        String name,
        LocalDate startDate,
        LocalDate endDate,
        Integer capacity,
        CohortStatus status
) {
}
