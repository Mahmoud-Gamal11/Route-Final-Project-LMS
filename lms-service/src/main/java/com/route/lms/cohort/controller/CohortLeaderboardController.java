package com.route.lms.cohort.controller;

import com.route.lms.cohort.dto.LeaderboardEntryResponse;
import com.route.lms.cohort.service.CohortLeaderboardService;
import com.route.lms.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/cohorts")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Cohorts", description = "Cohort leaderboard and student/instructor views")
public class CohortLeaderboardController {

    private final CohortLeaderboardService cohortLeaderboardService;

    @GetMapping("/{id}/leaderboard")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get top 10 students in a cohort sorted by final grade desc, name asc")
    public ResponseEntity<ApiResponse<List<LeaderboardEntryResponse>>> getLeaderboard(
            @PathVariable Long id,
            Authentication authentication
    ) {
        List<LeaderboardEntryResponse> leaderboard = cohortLeaderboardService.getLeaderboard(id, authentication.getName());
        return ResponseEntity.ok(ApiResponse.ok(leaderboard));
    }
}
