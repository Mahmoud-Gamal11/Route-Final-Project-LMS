package com.route.lms.course.controller;

import com.route.lms.common.response.ApiResponse;
import com.route.lms.common.response.PagedResponse;
import com.route.lms.course.dto.CourseDetailsResponse;
import com.route.lms.course.dto.CourseResponse;
import com.route.lms.course.dto.CourseSummaryResponse;
import com.route.lms.course.dto.CreateCourseRequest;
import com.route.lms.course.dto.UpdateCourseRequest;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.service.CourseService;
import com.route.lms.lesson.dto.CreateLessonRequest;
import com.route.lms.lesson.dto.LessonResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/courses")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Courses", description = "Course catalog management (JWT required)")
public class CourseController {

    private final CourseService courseService;

    @PostMapping
    @PreAuthorize("hasAnyRole('INSTRUCTOR','ADMIN')")
    @Operation(summary = "Create a DRAFT course (INSTRUCTOR or ADMIN). 201, 400, 401, 403, 409.")
    public ResponseEntity<ApiResponse<CourseResponse>> create(
            @Valid @RequestBody CreateCourseRequest request, Authentication auth) {
        CourseResponse body = courseService.createCourse(request, auth.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok("Course created", body));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('INSTRUCTOR','ADMIN')")
    @Operation(summary = "Update a course (owner instructor or ADMIN). 200, 400, 403, 404, 409.")
    public ResponseEntity<ApiResponse<CourseResponse>> update(
            @PathVariable Long id, @Valid @RequestBody UpdateCourseRequest request, Authentication auth) {
        return ResponseEntity.ok(ApiResponse.ok("Course updated", courseService.updateCourse(id, request, auth.getName())));
    }

    @PostMapping("/{id}/lessons")
    @PreAuthorize("hasAnyRole('INSTRUCTOR','ADMIN')")
    @Operation(summary = "Add a lesson (owner instructor or ADMIN). 201, 400, 403, 404, 409 on duplicate orderIndex.")
    public ResponseEntity<ApiResponse<LessonResponse>> addLesson(
            @PathVariable Long id, @Valid @RequestBody CreateLessonRequest request, Authentication auth) {
        LessonResponse body = courseService.addLesson(id, request, auth.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok("Lesson added", body));
    }

    @PatchMapping("/{id}/publish")
    @PreAuthorize("hasAnyRole('INSTRUCTOR','ADMIN')")
    @Operation(summary = "Publish a DRAFT course with at least one lesson. 200, 403, 404, 409.")
    public ResponseEntity<ApiResponse<CourseResponse>> publish(@PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(ApiResponse.ok("Course published", courseService.publishCourse(id, auth.getName())));
    }

    @PatchMapping("/{id}/archive")
    @PreAuthorize("hasAnyRole('INSTRUCTOR','ADMIN')")
    @Operation(summary = "Archive a PUBLISHED course. 200, 403, 404, 409.")
    public ResponseEntity<ApiResponse<CourseResponse>> archive(@PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(ApiResponse.ok("Course archived", courseService.archiveCourse(id, auth.getName())));
    }

    @GetMapping
    @Operation(summary = "List PUBLISHED courses with q, level, tag filters; page (0), size (10, max 50), sort=title|newest.")
    public ResponseEntity<ApiResponse<PagedResponse<CourseSummaryResponse>>> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) CourseLevel level,
            @RequestParam(required = false) String tag,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "newest") String sort) {
        return ResponseEntity.ok(ApiResponse.ok(courseService.listPublishedCourses(q, level, tag, page, size, sort)));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Course details with instructor, tags and lessons ordered by orderIndex (cached 10 min).")
    public ResponseEntity<ApiResponse<CourseDetailsResponse>> details(@PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(ApiResponse.ok(courseService.getCourseDetails(id, auth.getName())));
    }
}
