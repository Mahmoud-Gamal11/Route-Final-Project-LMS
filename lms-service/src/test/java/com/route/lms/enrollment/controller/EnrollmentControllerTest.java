package com.route.lms.enrollment.controller;

import com.route.lms.common.response.PagedResponse;
import com.route.lms.enrollment.dto.CohortRosterItemResponse;
import com.route.lms.enrollment.dto.EnrollmentResponse;
import com.route.lms.enrollment.dto.MyEnrollmentResponse;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.service.EnrollmentService;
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

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EnrollmentController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class EnrollmentControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private EnrollmentService enrollmentService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private UserDetailsService userDetailsService;

    @Test
    void enrollWithoutTokenReturns401() throws Exception {
        mockMvc.perform(post("/api/v1/cohorts/1/enrollments"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(enrollmentService);
    }

    @Test
    @WithMockUser(username = "inst@route.com", roles = "INSTRUCTOR")
    void instructorCannotEnrollReturns403() throws Exception {
        mockMvc.perform(post("/api/v1/cohorts/1/enrollments"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(enrollmentService);
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void studentEnrollsReturns201() throws Exception {
        when(enrollmentService.enroll(1L, "student@route.com")).thenReturn(new EnrollmentResponse(
                10L, 5L, 1L, "Cohort 1", "Spring Boot", EnrollmentStatus.ACTIVE, LocalDateTime.now()));

        mockMvc.perform(post("/api/v1/cohorts/1/enrollments"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(10))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void studentWithdrawsReturns200() throws Exception {
        when(enrollmentService.withdraw(10L, "student@route.com")).thenReturn(new EnrollmentResponse(
                10L, 5L, 1L, "Cohort 1", "Spring Boot", EnrollmentStatus.WITHDRAWN, LocalDateTime.now()));

        mockMvc.perform(delete("/api/v1/enrollments/10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void studentGetsMyEnrollmentsReturns200() throws Exception {
        when(enrollmentService.getMyEnrollments("student@route.com")).thenReturn(List.of(
                new MyEnrollmentResponse(10L, 1L, "Cohort 1", 2L, "Spring Boot",
                        EnrollmentStatus.ACTIVE, LocalDateTime.now(), 0)));

        mockMvc.perform(get("/api/v1/enrollments/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].courseTitle").value("Spring Boot"));
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void studentCannotAccessCohortRosterReturns403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/cohorts/1/enrollments"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(enrollmentService);
    }

    @Test
    @WithMockUser(username = "inst@route.com", roles = "INSTRUCTOR")
    void instructorCanAccessCohortRosterReturns200() throws Exception {
        when(enrollmentService.getCohortRoster(1L, 0, 10, "inst@route.com")).thenReturn(new PagedResponse<>(
                List.of(new CohortRosterItemResponse(5L, "Ahmed", "ahmed@route.com",
                        EnrollmentStatus.ACTIVE, LocalDateTime.now())),
                0, 10, 1, 1));

        mockMvc.perform(get("/api/v1/admin/cohorts/1/enrollments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].email").value("ahmed@route.com"))
                .andExpect(jsonPath("$.data.items[0].password").doesNotExist());
    }
}
