package com.route.lms.course.dto;

import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "Summary item in paginated course listing")
public record CourseSummaryResponse(
        Long id,
        String title,
        String description,
        CourseLevel level,
        CourseStatus status,
        String instructorName,
        LocalDateTime createdAt
) {
}
