package com.route.lms.lesson.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@Schema(description = "Request to add a lesson to a course")
public record CreateLessonRequest(
        @Schema(description = "Lesson title", example = "Introduction to Spring Boot")
        @NotBlank(message = "Lesson title is required")
        @Size(max = 200, message = "Lesson title must not exceed 200 characters")
        String title,

        @Schema(description = "Lesson content shown to enrolled students")
        @NotBlank(message = "Lesson content is required")
        String content,

        @Schema(description = "1-based display order within the course", example = "1")
        @NotNull(message = "Order index is required")
        @Min(value = 1, message = "Order index must be at least 1")
        Integer orderIndex,

        @Schema(description = "Lesson duration in minutes", example = "45")
        @NotNull(message = "Duration is required")
        @Positive(message = "Duration must be greater than 0")
        Integer durationMinutes
) {
}
