package com.route.lms.course.dto;

import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.lesson.dto.LessonResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "Full course details including instructor, tags, and ordered lessons")
public record CourseDetailsResponse(
        Long id,
        String title,
        String description,
        CourseLevel level,
        CourseStatus status,
        Long instructorId,
        String instructorName,
        List<String> tags,
        List<LessonResponse> lessons,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
