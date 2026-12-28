package com.route.lms.report.controller;

import com.route.lms.report.dto.CohortReportResponse;
import com.route.lms.report.service.ReportService;
import com.route.lms.security.config.SecurityConfig;
import com.route.lms.security.filter.RestAccessDeniedHandler;
import com.route.lms.security.filter.RestAuthenticationEntryPoint;
import com.route.lms.security.jwt.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReportController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class ReportControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ReportService reportService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private UserDetailsService userDetailsService;

    @Test
    void unauthenticatedRequestReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reports/cohorts").param("minEnrollments", "5"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(reportService);
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void studentReceives403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reports/cohorts").param("minEnrollments", "5"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(reportService);
    }

    @Test
    @WithMockUser(roles = "INSTRUCTOR")
    void instructorReceives403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reports/cohorts").param("minEnrollments", "5"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(reportService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminGets200WithExpectedResponseEnvelopeAndFields() throws Exception {
        when(reportService.getCohortReports(5)).thenReturn(List.of(
                new CohortReportResponse(10L, "Spring Boot Mastery", "Spring Boot - Feb 2027", 12L, 10L, new BigDecimal("88.50")),
                new CohortReportResponse(11L, "Java Core", "Java - Mar 2027", 6L, 0L, null)
        ));

        mockMvc.perform(get("/api/v1/admin/reports/cohorts").param("minEnrollments", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].cohortId").value(10))
                .andExpect(jsonPath("$.data[0].courseTitle").value("Spring Boot Mastery"))
                .andExpect(jsonPath("$.data[0].cohortName").value("Spring Boot - Feb 2027"))
                .andExpect(jsonPath("$.data[0].enrolledCount").value(12))
                .andExpect(jsonPath("$.data[0].passedCount").value(10))
                .andExpect(jsonPath("$.data[0].averageFinalGrade").value(88.50))
                .andExpect(jsonPath("$.data[1].cohortId").value(11))
                .andExpect(jsonPath("$.data[1].averageFinalGrade").doesNotExist());

        verify(reportService).getCohortReports(5);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void emptyResultsReturn200WithEmptyArray() throws Exception {
        when(reportService.getCohortReports(50)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/admin/reports/cohorts").param("minEnrollments", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void missingMinEnrollmentsReturns400ValidationError() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reports/cohorts"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.minEnrollments").exists());
        verifyNoInteractions(reportService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void nonNumericMinEnrollmentsReturns400ValidationError() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reports/cohorts").param("minEnrollments", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.minEnrollments").exists());
        verifyNoInteractions(reportService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void zeroMinEnrollmentsReturns400ValidationError() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reports/cohorts").param("minEnrollments", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.minEnrollments").exists());
        verifyNoInteractions(reportService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void negativeMinEnrollmentsReturns400ValidationError() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reports/cohorts").param("minEnrollments", "-3"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.minEnrollments").exists());
        verifyNoInteractions(reportService);
    }
}
