package com.route.lms.submission.controller;

import com.route.lms.common.exception.BusinessRuleException;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.security.config.SecurityConfig;
import com.route.lms.security.filter.RestAccessDeniedHandler;
import com.route.lms.security.filter.RestAuthenticationEntryPoint;
import com.route.lms.security.jwt.JwtService;
import com.route.lms.submission.dto.SubmissionResponse;
import com.route.lms.submission.entity.SubmissionStatus;
import com.route.lms.submission.service.SubmissionService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SubmissionController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class SubmissionControllerTest {

    private static final String SUBMIT_URL = "/api/v1/assignments/50/submissions";
    private static final String GET_URL = "/api/v1/submissions/900";
    private static final String VALID_BODY = """
            {"content":"https://github.com/student/spring-boot-solution"}""";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SubmissionService submissionService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserDetailsService userDetailsService;

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void validStudentSubmissionReturns201WithResponseDto() throws Exception {
        when(submissionService.submit(eq(50L), any(), eq("student@route.com")))
                .thenReturn(sampleResponse(false));

        mockMvc.perform(post(SUBMIT_URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(900))
                .andExpect(jsonPath("$.data.assignmentId").value(50))
                .andExpect(jsonPath("$.data.studentId").value(20))
                .andExpect(jsonPath("$.data.late").value(false))
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void fixedPenaltyLateSubmissionReturns201WithLateTrue() throws Exception {
        when(submissionService.submit(eq(50L), any(), eq("student@route.com")))
                .thenReturn(sampleResponse(true));

        mockMvc.perform(post(SUBMIT_URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.late").value(true));
    }

    @Test
    void missingJwtOnSubmitReturns401() throws Exception {
        mockMvc.perform(post(SUBMIT_URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(submissionService);
    }

    @Test
    @WithMockUser(username = "instructor@route.com", roles = "INSTRUCTOR")
    void instructorCannotSubmitReturns403() throws Exception {
        mockMvc.perform(post(SUBMIT_URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(submissionService);
    }

    @Test
    @WithMockUser(username = "admin@route.com", roles = "ADMIN")
    void adminCannotSubmitReturns403() throws Exception {
        mockMvc.perform(post(SUBMIT_URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(submissionService);
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void blankContentReturns400ValidationError() throws Exception {
        mockMvc.perform(post(SUBMIT_URL).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(submissionService);
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void missingAssignmentReturns404() throws Exception {
        when(submissionService.submit(eq(999L), any(), eq("student@route.com")))
                .thenThrow(new ResourceNotFoundException("ASSIGNMENT_NOT_FOUND", "Assignment not found"));

        mockMvc.perform(post("/api/v1/assignments/999/submissions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ASSIGNMENT_NOT_FOUND"));
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void noActiveEnrollmentReturns403() throws Exception {
        when(submissionService.submit(eq(50L), any(), eq("student@route.com")))
                .thenThrow(new AccessDeniedException("ACTIVE_ENROLLMENT_REQUIRED"));

        mockMvc.perform(post(SUBMIT_URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void duplicateSubmissionReturns409() throws Exception {
        when(submissionService.submit(eq(50L), any(), eq("student@route.com")))
                .thenThrow(new ConflictException("DUPLICATE_SUBMISSION", "Student has already submitted this assignment"));

        mockMvc.perform(post(SUBMIT_URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_SUBMISSION"));
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void lateRejectLateSubmissionReturns422DeadlinePassed() throws Exception {
        when(submissionService.submit(eq(50L), any(), eq("student@route.com")))
                .thenThrow(new BusinessRuleException("DEADLINE_PASSED", "Assignment deadline has passed"));

        mockMvc.perform(post(SUBMIT_URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("DEADLINE_PASSED"));
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void ownerStudentCanViewSubmissionReturns200() throws Exception {
        when(submissionService.getSubmission(900L, "student@route.com")).thenReturn(sampleResponse(false));

        mockMvc.perform(get(GET_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(900));
    }

    @Test
    @WithMockUser(username = "instructor@route.com", roles = "INSTRUCTOR")
    void owningInstructorCanViewSubmissionReturns200() throws Exception {
        when(submissionService.getSubmission(900L, "instructor@route.com")).thenReturn(sampleResponse(false));

        mockMvc.perform(get(GET_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(900));
    }

    @Test
    @WithMockUser(username = "admin@route.com", roles = "ADMIN")
    void adminCanViewSubmissionReturns200() throws Exception {
        when(submissionService.getSubmission(900L, "admin@route.com")).thenReturn(sampleResponse(false));

        mockMvc.perform(get(GET_URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(900));
    }

    @Test
    @WithMockUser(username = "other-student@route.com", roles = "STUDENT")
    void unauthorizedViewerReceives404ToHideExistence() throws Exception {
        when(submissionService.getSubmission(900L, "other-student@route.com"))
                .thenThrow(new ResourceNotFoundException("SUBMISSION_NOT_FOUND", "Submission not found"));

        mockMvc.perform(get(GET_URL))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SUBMISSION_NOT_FOUND"));
    }

    private static SubmissionResponse sampleResponse(boolean late) {
        return new SubmissionResponse(
                900L,
                50L,
                "Assignment 1",
                20L,
                "Ahmed Student",
                "https://github.com/student/spring-boot-solution",
                LocalDateTime.of(2027, 2, 16, 12, 0),
                late,
                null,
                null,
                null,
                SubmissionStatus.SUBMITTED
        );
    }
}
