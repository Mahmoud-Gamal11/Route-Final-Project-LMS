package com.route.lms.lesson.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Lesson details")
public record LessonResponse(
        Long id,
        String title,
        String content,
        Integer orderIndex,
        Integer durationMinutes
) {
}
