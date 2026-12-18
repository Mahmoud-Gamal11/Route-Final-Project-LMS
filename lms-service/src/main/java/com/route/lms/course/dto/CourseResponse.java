package com.route.lms.course.dto;

import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "Course representation returned after creation, update, or status transitions")
public record CourseResponse(
        Long id,
        String title,
        String description,
        CourseLevel level,
        CourseStatus status,
        Long instructorId,
        String instructorName,
        List<String> tags,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
