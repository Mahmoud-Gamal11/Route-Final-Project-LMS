package com.route.lms.enrollment.controller;

import com.route.lms.common.response.ApiResponse;
import com.route.lms.common.response.PagedResponse;
import com.route.lms.enrollment.dto.CohortRosterItemResponse;
import com.route.lms.enrollment.dto.EnrollmentResponse;
import com.route.lms.enrollment.dto.MyEnrollmentResponse;
import com.route.lms.enrollment.service.EnrollmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Enrollments", description = "Student enrollment, withdrawal, and cohort roster endpoints")
public class EnrollmentController {

    private final EnrollmentService enrollmentService;

    @PostMapping("/cohorts/{id}/enrollments")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Enroll authenticated student into an OPEN cohort (STUDENT only)")
    public ResponseEntity<ApiResponse<EnrollmentResponse>> enroll(
            @PathVariable Long id,
            Authentication authentication
    ) {
        EnrollmentResponse response = enrollmentService.enroll(id, authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Enrolled successfully", response));
    }

    @DeleteMapping("/enrollments/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Withdraw from an enrollment (owning STUDENT only, cohort not COMPLETED)")
    public ResponseEntity<ApiResponse<EnrollmentResponse>> withdraw(
            @PathVariable Long id,
            Authentication authentication
    ) {
        EnrollmentResponse response = enrollmentService.withdraw(id, authentication.getName());
        return ResponseEntity.ok(ApiResponse.ok("Enrollment withdrawn", response));
    }

    @GetMapping("/enrollments/me")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "List authenticated student's enrollments (STUDENT only)")
    public ResponseEntity<ApiResponse<List<MyEnrollmentResponse>>> myEnrollments(Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.ok(enrollmentService.getMyEnrollments(authentication.getName())));
    }

    @GetMapping("/admin/cohorts/{id}/enrollments")
    @PreAuthorize("hasAnyRole('ADMIN', 'INSTRUCTOR')")
    @Operation(summary = "Get paginated cohort roster (ADMIN or owning course INSTRUCTOR)")
    public ResponseEntity<ApiResponse<PagedResponse<CohortRosterItemResponse>>> cohortRoster(
            @PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            Authentication authentication
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                enrollmentService.getCohortRoster(id, page, size, authentication.getName())
        ));
    }
}
