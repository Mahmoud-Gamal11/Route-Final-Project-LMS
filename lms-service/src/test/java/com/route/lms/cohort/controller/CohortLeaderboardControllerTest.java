package com.route.lms.cohort.controller;

import com.route.lms.cohort.dto.LeaderboardEntryResponse;
import com.route.lms.cohort.service.CohortLeaderboardService;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.security.config.SecurityConfig;
import com.route.lms.security.filter.RestAccessDeniedHandler;
import com.route.lms.security.filter.RestAuthenticationEntryPoint;
import com.route.lms.security.jwt.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CohortLeaderboardController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class CohortLeaderboardControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private CohortLeaderboardService leaderboardService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private UserDetailsService userDetailsService;

    @Test
    void unauthenticatedRequestReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/cohorts/100/leaderboard"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(leaderboardService);
    }

    @Test
    @WithMockUser(username = "stud@route.com", roles = "STUDENT")
    void authorizedStudentReceivesTopTenLeaderboard() throws Exception {
        when(leaderboardService.getLeaderboard(100L, "stud@route.com")).thenReturn(List.of(
                new LeaderboardEntryResponse(1, 20L, "Mona", new BigDecimal("95.00"), EnrollmentStatus.PASSED),
                new LeaderboardEntryResponse(2, 21L, "Ahmed", new BigDecimal("90.00"), EnrollmentStatus.PASSED)
        ));

        mockMvc.perform(get("/api/v1/cohorts/100/leaderboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].rank").value(1))
                .andExpect(jsonPath("$.data[0].studentName").value("Mona"))
                .andExpect(jsonPath("$.data[1].rank").value(2));
    }

    @Test
    @WithMockUser(username = "outsider@route.com", roles = "STUDENT")
    void unauthorizedUserReceives403() throws Exception {
        when(leaderboardService.getLeaderboard(100L, "outsider@route.com"))
                .thenThrow(new AccessDeniedException("Forbidden"));

        mockMvc.perform(get("/api/v1/cohorts/100/leaderboard"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @WithMockUser(username = "inst@route.com", roles = "INSTRUCTOR")
    void missingCohortReturns404() throws Exception {
        when(leaderboardService.getLeaderboard(404L, "inst@route.com"))
                .thenThrow(new ResourceNotFoundException("COHORT_NOT_FOUND", "Cohort not found"));

        mockMvc.perform(get("/api/v1/cohorts/404/leaderboard"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COHORT_NOT_FOUND"));
    }
}
