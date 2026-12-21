package com.route.lms.submission.controller;

import com.route.lms.common.response.ApiResponse;
import com.route.lms.submission.dto.CreateSubmissionRequest;
import com.route.lms.submission.dto.GradeSubmissionRequest;
import com.route.lms.submission.dto.SubmissionResponse;
import com.route.lms.submission.service.SubmissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Submissions", description = "Assignment submission creation and retrieval")
public class SubmissionController {

    private final SubmissionService submissionService;

    @PostMapping("/assignments/{id}/submissions")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Submit an assignment (ACTIVE enrolled STUDENT only)")
    public ResponseEntity<ApiResponse<SubmissionResponse>> submit(
            @PathVariable Long id,
            @Valid @RequestBody CreateSubmissionRequest request,
            Authentication authentication
    ) {
        SubmissionResponse created = submissionService.submit(id, request, authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Assignment submitted successfully", created));
    }

    @GetMapping("/submissions/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "View a submission (author STUDENT, owning course INSTRUCTOR, or ADMIN; 404 otherwise)")
    public ResponseEntity<ApiResponse<SubmissionResponse>> getSubmission(
            @PathVariable Long id,
            Authentication authentication
    ) {
        SubmissionResponse submission = submissionService.getSubmission(id, authentication.getName());
        return ResponseEntity.ok(ApiResponse.ok(submission));
    }

    @PutMapping("/submissions/{id}/grade")
    @PreAuthorize("hasRole('INSTRUCTOR')")
    @Operation(summary = "Grade a submission (owning course INSTRUCTOR only)")
    public ResponseEntity<ApiResponse<SubmissionResponse>> gradeSubmission(
            @PathVariable Long id,
            @Valid @RequestBody GradeSubmissionRequest request,
            Authentication authentication
    ) {
        SubmissionResponse graded = submissionService.gradeSubmission(id, request, authentication.getName());
        return ResponseEntity.ok(ApiResponse.ok("Submission graded successfully", graded));
    }
}
