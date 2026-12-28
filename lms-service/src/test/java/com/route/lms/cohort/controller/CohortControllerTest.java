package com.route.lms.cohort.controller;

import com.route.lms.cohort.dto.CohortClosureResponse;
import com.route.lms.cohort.dto.CohortResponse;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.service.CohortClosureService;
import com.route.lms.cohort.service.CohortService;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.security.config.SecurityConfig;
import com.route.lms.security.filter.RestAccessDeniedHandler;
import com.route.lms.security.filter.RestAuthenticationEntryPoint;
import com.route.lms.security.jwt.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CohortController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class CohortControllerTest {

    private static final String VALID_BODY = """
            {"courseId":1,"name":"Spring Boot - Feb 2027","startDate":"2027-02-01","endDate":"2027-04-01","capacity":30}""";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private CohortService cohortService;
    @MockitoBean private CohortClosureService cohortClosureService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private UserDetailsService userDetailsService;

    @Test
    void openCohortWithoutTokenReturns401() throws Exception {
        mockMvc.perform(post("/api/v1/admin/cohorts").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(cohortService);
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void studentCannotOpenCohortReturns403() throws Exception {
        mockMvc.perform(post("/api/v1/admin/cohorts").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(cohortService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void invalidCohortBodyReturns400() throws Exception {
        String invalid = """
                {"courseId":1,"name":"","startDate":"2027-04-01","endDate":"2027-02-01","capacity":300}""";
        mockMvc.perform(post("/api/v1/admin/cohorts").contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(cohortService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminOpensCohortReturns201() throws Exception {
        when(cohortService.openCohort(any())).thenReturn(new CohortResponse(
                10L, 1L, "Spring Boot", "Spring Boot - Feb 2027",
                LocalDate.of(2027, 2, 1), LocalDate.of(2027, 4, 1), 30, CohortStatus.OPEN));

        mockMvc.perform(post("/api/v1/admin/cohorts").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(10))
                .andExpect(jsonPath("$.data.status").value("OPEN"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminUpdatesCohortStatusReturns200() throws Exception {
        when(cohortService.updateStatus(any(), any())).thenReturn(new CohortResponse(
                10L, 1L, "Spring Boot", "Spring Boot - Feb 2027",
                LocalDate.of(2027, 2, 1), LocalDate.of(2027, 4, 1), 30, CohortStatus.IN_PROGRESS));

        mockMvc.perform(patch("/api/v1/admin/cohorts/10/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));
    }

    @Test
    void closeCohortWithoutTokenReturns401() throws Exception {
        mockMvc.perform(post("/api/v1/admin/cohorts/10/close"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(cohortClosureService);
    }

    @Test
    @WithMockUser(roles = "INSTRUCTOR")
    void instructorCannotCloseCohortReturns403() throws Exception {
        mockMvc.perform(post("/api/v1/admin/cohorts/10/close"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(cohortClosureService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminClosesCohortReturns200() throws Exception {
        when(cohortClosureService.closeCohort(10L)).thenReturn(new CohortClosureResponse(
                10L, "Spring Boot - Feb 2027", CohortStatus.COMPLETED, 5, 4, 1, 4));

        mockMvc.perform(post("/api/v1/admin/cohorts/10/close"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cohortId").value(10))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.certificatesIssued").value(4));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void closingNonInProgressCohortReturns409() throws Exception {
        when(cohortClosureService.closeCohort(10L))
                .thenThrow(new ConflictException("COHORT_NOT_IN_PROGRESS", "Cohort must be IN_PROGRESS"));

        mockMvc.perform(post("/api/v1/admin/cohorts/10/close"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COHORT_NOT_IN_PROGRESS"));
    }
}
