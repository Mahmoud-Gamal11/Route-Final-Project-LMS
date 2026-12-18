package com.route.lms.progress.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "Lesson completion progress record")
public record LessonProgressResponse(
        Long id,
        Long enrollmentId,
        Long lessonId,
        String lessonTitle,
        LocalDateTime completedAt
) {
}
