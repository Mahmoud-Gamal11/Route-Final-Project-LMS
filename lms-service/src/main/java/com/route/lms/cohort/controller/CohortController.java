package com.route.lms.cohort.controller;

import com.route.lms.cohort.dto.CohortClosureResponse;
import com.route.lms.cohort.dto.CohortResponse;
import com.route.lms.cohort.dto.OpenCohortRequest;
import com.route.lms.cohort.dto.UpdateCohortStatusRequest;
import com.route.lms.cohort.service.CohortClosureService;
import com.route.lms.cohort.service.CohortService;
import com.route.lms.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/cohorts")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Cohorts (Admin)", description = "Admin cohort lifecycle management")
public class CohortController {

    private final CohortService cohortService;
    private final CohortClosureService cohortClosureService;

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Open a cohort for a PUBLISHED course (ADMIN only)")
    public ResponseEntity<ApiResponse<CohortResponse>> openCohort(@Valid @RequestBody OpenCohortRequest request) {
        CohortResponse created = cohortService.openCohort(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Cohort opened successfully", created));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Transition cohort status (OPEN -> IN_PROGRESS|CANCELLED, IN_PROGRESS -> CANCELLED)")
    public ResponseEntity<ApiResponse<CohortResponse>> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateCohortStatusRequest request
    ) {
        CohortResponse updated = cohortService.updateStatus(id, request);
        return ResponseEntity.ok(ApiResponse.ok("Cohort status updated", updated));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Atomically close an IN_PROGRESS cohort, grade enrollments, and issue certificates (ADMIN only)")
    public ResponseEntity<ApiResponse<CohortClosureResponse>> closeCohort(@PathVariable Long id) {
        CohortClosureResponse response = cohortClosureService.closeCohort(id);
        return ResponseEntity.ok(ApiResponse.ok("Cohort closed successfully", response));
    }
}
