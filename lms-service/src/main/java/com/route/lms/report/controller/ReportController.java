package com.route.lms.report.controller;

import com.route.lms.common.response.ApiResponse;
import com.route.lms.report.dto.CohortReportResponse;
import com.route.lms.report.service.ReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/reports")
@Validated
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Reports (Admin)", description = "Admin cohort reporting via read-only JPA view")
public class ReportController {

    private final ReportService reportService;

    @GetMapping("/cohorts")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Get cohort report for cohorts with at least minEnrollments enrollments (ADMIN only)")
    public ResponseEntity<ApiResponse<List<CohortReportResponse>>> getCohortReports(
            @Parameter(description = "Minimum number of non-withdrawn enrollments required (must be >= 1)", required = true, example = "5")
            @RequestParam("minEnrollments")
            @Min(value = 1, message = "minEnrollments must be at least 1")
            int minEnrollments
    ) {
        List<CohortReportResponse> reports = reportService.getCohortReports(minEnrollments);
        return ResponseEntity.ok(ApiResponse.ok(reports));
    }
}
