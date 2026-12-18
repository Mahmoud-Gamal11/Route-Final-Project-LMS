package com.route.lms.progress.controller;

import com.route.lms.common.response.ApiResponse;
import com.route.lms.progress.dto.LessonProgressResponse;
import com.route.lms.progress.service.LessonProgressService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/enrollments")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Lesson Progress", description = "Student lesson completion tracking")
public class LessonProgressController {

    private final LessonProgressService lessonProgressService;

    @PostMapping("/{id}/lessons/{lessonId}/complete")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Mark a lesson as completed for an active enrollment (idempotent, STUDENT only)")
    public ResponseEntity<ApiResponse<LessonProgressResponse>> completeLesson(
            @PathVariable Long id,
            @PathVariable Long lessonId,
            Authentication authentication
    ) {
        LessonProgressResponse response = lessonProgressService.completeLesson(id, lessonId, authentication.getName());
        return ResponseEntity.ok(ApiResponse.ok("Lesson completed", response));
    }
}
