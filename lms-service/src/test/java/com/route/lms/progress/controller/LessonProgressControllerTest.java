package com.route.lms.progress.controller;

import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.progress.dto.LessonProgressResponse;
import com.route.lms.progress.service.LessonProgressService;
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

import java.time.LocalDateTime;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LessonProgressController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class LessonProgressControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private LessonProgressService lessonProgressService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private UserDetailsService userDetailsService;

    @Test
    void completeLessonWithoutTokenReturns401() throws Exception {
        mockMvc.perform(post("/api/v1/enrollments/15/lessons/7/complete"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(lessonProgressService);
    }

    @Test
    @WithMockUser(username = "inst@route.com", roles = "INSTRUCTOR")
    void instructorCannotCompleteLessonReturns403() throws Exception {
        mockMvc.perform(post("/api/v1/enrollments/15/lessons/7/complete"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(lessonProgressService);
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void studentCompletesLessonIdempotentlyReturns200() throws Exception {
        LessonProgressResponse response = new LessonProgressResponse(
                101L, 15L, 7L, "Intro to Java", LocalDateTime.of(2026, 12, 18, 10, 30)
        );
        when(lessonProgressService.completeLesson(15L, 7L, "student@route.com")).thenReturn(response);

        mockMvc.perform(post("/api/v1/enrollments/15/lessons/7/complete"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(101))
                .andExpect(jsonPath("$.data.enrollmentId").value(15))
                .andExpect(jsonPath("$.data.lessonId").value(7));

        mockMvc.perform(post("/api/v1/enrollments/15/lessons/7/complete"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(101));
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void missingEnrollmentReturns404() throws Exception {
        when(lessonProgressService.completeLesson(999L, 7L, "student@route.com"))
                .thenThrow(new ResourceNotFoundException("ENROLLMENT_NOT_FOUND", "Enrollment not found"));

        mockMvc.perform(post("/api/v1/enrollments/999/lessons/7/complete"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ENROLLMENT_NOT_FOUND"));
    }

    @Test
    @WithMockUser(username = "other@route.com", roles = "STUDENT")
    void nonOwnerStudentReturns403() throws Exception {
        when(lessonProgressService.completeLesson(15L, 7L, "other@route.com"))
                .thenThrow(new AccessDeniedException("not owner"));

        mockMvc.perform(post("/api/v1/enrollments/15/lessons/7/complete"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
