package com.route.lms.course.dto;

import com.route.lms.course.entity.CourseLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "Request to update an existing non-archived course")
public record UpdateCourseRequest(
        @Schema(description = "Unique course title", example = "Spring Boot Microservices")
        @NotBlank(message = "Course title is required")
        @Size(min = 3, max = 150, message = "Course title must be between 3 and 150 characters")
        String title,

        @Schema(description = "Detailed course description")
        @NotBlank(message = "Course description is required")
        String description,

        @Schema(description = "Course difficulty level", example = "ADVANCED")
        @NotNull(message = "Course level is required")
        CourseLevel level,

        @Schema(description = "Optional tag names", example = "[\"java\", \"spring\"]")
        List<@NotBlank(message = "Tag name must not be blank") @Size(max = 100, message = "Tag name must not exceed 100 characters") String> tags
) {
}
