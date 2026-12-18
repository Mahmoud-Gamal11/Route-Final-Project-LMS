package com.route.lms.course.controller;

import com.route.lms.course.dto.CourseResponse;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.service.CourseService;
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
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CourseController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class CourseControllerTest {

    private static final String VALID_BODY = """
            {"title":"Spring Boot","description":"Learn Spring","level":"BEGINNER","tags":["java"]}""";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private CourseService courseService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private UserDetailsService userDetailsService;

    @Test
    void createWithoutTokenReturns401() throws Exception {
        mockMvc.perform(post("/api/v1/courses").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(courseService);
    }

    @Test
    @WithMockUser(username = "student@route.com", roles = "STUDENT")
    void studentCreatingCourseReturns403() throws Exception {
        mockMvc.perform(post("/api/v1/courses").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(courseService);
    }

    @Test
    @WithMockUser(username = "inst@route.com", roles = "INSTRUCTOR")
    void invalidBodyReturns400WithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/v1/courses").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"ab\",\"description\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.title").exists())
                .andExpect(jsonPath("$.fieldErrors.description").exists())
                .andExpect(jsonPath("$.fieldErrors.level").exists());
        verifyNoInteractions(courseService);
    }

    @Test
    @WithMockUser(username = "inst@route.com", roles = "INSTRUCTOR")
    void instructorCreatesCourseReturns201AsDraft() throws Exception {
        when(courseService.createCourse(any(), eq("inst@route.com"))).thenReturn(new CourseResponse(
                1L, "Spring Boot", "Learn Spring", CourseLevel.BEGINNER, CourseStatus.DRAFT,
                7L, "Inst", List.of("java"), LocalDateTime.now(), LocalDateTime.now()));

        mockMvc.perform(post("/api/v1/courses").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.instructorId").value(7));
    }

    @Test
    @WithMockUser(username = "other@route.com", roles = "INSTRUCTOR")
    void nonOwnerInstructorUpdateReturns403() throws Exception {
        when(courseService.updateCourse(eq(1L), any(), eq("other@route.com")))
                .thenThrow(new AccessDeniedException("not owner"));

        mockMvc.perform(put("/api/v1/courses/1").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
