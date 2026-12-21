package com.route.lms.assignment.controller;

import com.route.lms.assignment.dto.AssignmentResponse;
import com.route.lms.assignment.entity.LatePolicy;
import com.route.lms.assignment.service.AssignmentService;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.security.config.SecurityConfig;
import com.route.lms.security.filter.RestAccessDeniedHandler;
import com.route.lms.security.filter.RestAuthenticationEntryPoint;
import com.route.lms.security.jwt.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AssignmentController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class AssignmentControllerTest {

    private static final String ENDPOINT = "/api/v1/cohorts/10/assignments";

    private static final String VALID_FIXED_PENALTY_BODY = """
            {
              "title": "Spring Boot Assignment 1",
              "description": "Build a REST API using Spring Boot.",
              "maxScore": 100,
              "dueAt": "2027-02-15T23:59:00",
              "latePolicy": "FIXED_PENALTY",
              "penaltyPercent": 10
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AssignmentService assignmentService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserDetailsService userDetailsService;

    @Test
    @WithMockUser(username = "owner@route.com", roles = "INSTRUCTOR")
    void validRequestByInstructorReturns201WithAssignmentResponse() throws Exception {
        AssignmentResponse response = new AssignmentResponse(
                55L,
                10L,
                "Spring Boot Assignment 1",
                "Build a REST API using Spring Boot.",
                100,
                LocalDateTime.of(2027, 2, 15, 23, 59),
                LatePolicy.FIXED_PENALTY,
                10
        );
        when(assignmentService.createAssignment(eq(10L), any(), eq("owner@route.com"))).thenReturn(response);

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_FIXED_PENALTY_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(55))
                .andExpect(jsonPath("$.data.cohortId").value(10))
                .andExpect(jsonPath("$.data.title").value("Spring Boot Assignment 1"))
                .andExpect(jsonPath("$.data.maxScore").value(100))
                .andExpect(jsonPath("$.data.latePolicy").value("FIXED_PENALTY"))
                .andExpect(jsonPath("$.data.penaltyPercent").value(10));
    }

    @Test
    void missingJwtReturns401() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_FIXED_PENALTY_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(assignmentService);
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void studentRoleReturns403() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_FIXED_PENALTY_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(assignmentService);
    }

    @Test
    @WithMockUser(username = "admin@route.com", roles = "ADMIN")
    void adminRoleIsNotGrantedAssignmentCreationPermissionReturns403() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_FIXED_PENALTY_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(assignmentService);
    }

    @Test
    @WithMockUser(username = "other@route.com", roles = "INSTRUCTOR")
    void nonOwnerInstructorReturns403() throws Exception {
        when(assignmentService.createAssignment(eq(10L), any(), eq("other@route.com")))
                .thenThrow(new AccessDeniedException("Only the owning course instructor can create assignments"));

        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_FIXED_PENALTY_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @WithMockUser(username = "owner@route.com", roles = "INSTRUCTOR")
    void missingCohortReturns404() throws Exception {
        when(assignmentService.createAssignment(eq(999L), any(), eq("owner@route.com")))
                .thenThrow(new ResourceNotFoundException("COHORT_NOT_FOUND", "Cohort not found"));

        mockMvc.perform(post("/api/v1/cohorts/999/assignments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_FIXED_PENALTY_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COHORT_NOT_FOUND"));
    }

    @Test
    @WithMockUser(username = "owner@route.com", roles = "INSTRUCTOR")
    void invalidTitleReturns400() throws Exception {
        String body = """
                {
                  "title": "   ",
                  "description": "Valid description",
                  "maxScore": 100,
                  "dueAt": "2027-02-15T23:59:00",
                  "latePolicy": "REJECT_LATE",
                  "penaltyPercent": null
                }
                """;
        mockMvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(assignmentService);
    }

    @Test
    @WithMockUser(username = "owner@route.com", roles = "INSTRUCTOR")
    void blankDescriptionReturns400() throws Exception {
        String body = """
                {
                  "title": "Assignment 1",
                  "description": "",
                  "maxScore": 100,
                  "dueAt": "2027-02-15T23:59:00",
                  "latePolicy": "REJECT_LATE",
                  "penaltyPercent": null
                }
                """;
        mockMvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(assignmentService);
    }

    @Test
    @WithMockUser(username = "owner@route.com", roles = "INSTRUCTOR")
    void invalidMaxScoreReturns400() throws Exception {
        String body = """
                {
                  "title": "Assignment 1",
                  "description": "Valid description",
                  "maxScore": 0,
                  "dueAt": "2027-02-15T23:59:00",
                  "latePolicy": "REJECT_LATE",
                  "penaltyPercent": null
                }
                """;
        mockMvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(assignmentService);
    }

    @Test
    @WithMockUser(username = "owner@route.com", roles = "INSTRUCTOR")
    void missingDueAtReturns400() throws Exception {
        String body = """
                {
                  "title": "Assignment 1",
                  "description": "Valid description",
                  "maxScore": 100,
                  "latePolicy": "REJECT_LATE",
                  "penaltyPercent": null
                }
                """;
        mockMvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(assignmentService);
    }

    @Test
    @WithMockUser(username = "owner@route.com", roles = "INSTRUCTOR")
    void invalidLatePolicyReturns400() throws Exception {
        String body = """
                {
                  "title": "Assignment 1",
                  "description": "Valid description",
                  "maxScore": 100,
                  "dueAt": "2027-02-15T23:59:00",
                  "latePolicy": "UNKNOWN_POLICY",
                  "penaltyPercent": null
                }
                """;
        mockMvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(assignmentService);
    }

    @Test
    @WithMockUser(username = "owner@route.com", roles = "INSTRUCTOR")
    void invalidPenaltyPercentReturns400() throws Exception {
        String body = """
                {
                  "title": "Assignment 1",
                  "description": "Valid description",
                  "maxScore": 100,
                  "dueAt": "2027-02-15T23:59:00",
                  "latePolicy": "FIXED_PENALTY",
                  "penaltyPercent": 51
                }
                """;
        mockMvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(assignmentService);
    }

    @Test
    @WithMockUser(username = "owner@route.com", roles = "INSTRUCTOR")
    void rejectLateWithPenaltyPercentReturns400() throws Exception {
        String body = """
                {
                  "title": "Assignment 1",
                  "description": "Valid description",
                  "maxScore": 100,
                  "dueAt": "2027-02-15T23:59:00",
                  "latePolicy": "REJECT_LATE",
                  "penaltyPercent": 10
                }
                """;
        mockMvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(assignmentService);
    }

    @Test
    @WithMockUser(username = "owner@route.com", roles = "INSTRUCTOR")
    void fixedPenaltyWithoutPenaltyPercentReturns400() throws Exception {
        String body = """
                {
                  "title": "Assignment 1",
                  "description": "Valid description",
                  "maxScore": 100,
                  "dueAt": "2027-02-15T23:59:00",
                  "latePolicy": "FIXED_PENALTY",
                  "penaltyPercent": null
                }
                """;
        mockMvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(assignmentService);
    }
}
