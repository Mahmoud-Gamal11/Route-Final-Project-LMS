package com.route.lms.testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.route.lms.notification.client.NotificationClient;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full end-to-end Route LMS journey running against REAL Oracle 23ai Free
 * ({@code ddl-auto=validate}) and REAL Redis 7 Testcontainers through the full
 * Spring Security + MockMvc + Service + Repository stack.
 */
@AutoConfigureMockMvc
class FullJourneyTestcontainersIT extends AbstractLmsTestcontainersIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private StringRedisTemplate stringRedisTemplate;

    @MockitoBean private NotificationClient notificationClient;

    @BeforeEach
    void setUp() {
        flushRedis();
        cleanDatabase();
        when(notificationClient.sendEnrollmentConfirmedAsync(any())).thenReturn(CompletableFuture.completedFuture(null));
        when(notificationClient.sendSubmissionGradedAsync(any())).thenReturn(CompletableFuture.completedFuture(null));
        when(notificationClient.sendCertificateIssuedAsync(any())).thenReturn(CompletableFuture.completedFuture(null));
    }

    @AfterEach
    void tearDown() {
        flushRedis();
        cleanDatabase();
    }

    @Test
    void fullLmsJourneyExecutesEndToEndAgainstRealOracleAndRedis() throws Exception {
        // Seed initial ADMIN directly (simulating ProdAdminBootstrapRunner)
        User admin = new User();
        admin.setFullName("Journey Admin");
        admin.setEmail("journey-admin@route.com");
        admin.setPassword(passwordEncoder.encode("AdminPass123!"));
        admin.setRole(Role.ADMIN);
        userRepository.saveAndFlush(admin);

        // 1. Register a student
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Journey Student",
                                "email", "journey-student@route.com",
                                "password", "StudentPass123!",
                                "phone", "01012345678"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.role").value("STUDENT"));

        // 2. Authenticate admin & student
        String adminToken = login("journey-admin@route.com", "AdminPass123!");
        String studentToken = login("journey-student@route.com", "StudentPass123!");

        // 3. Admin creates an instructor via official POST /api/v1/admin/users
        mockMvc.perform(post("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Journey Instructor",
                                "email", "journey-inst@route.com",
                                "password", "InstPass123!",
                                "phone", "01098765432"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.role").value("INSTRUCTOR"));
        String instructorToken = login("journey-inst@route.com", "InstPass123!");

        // 4. Instructor creates course, adds lesson, publishes course
        MvcResult courseRes = mockMvc.perform(post("/api/v1/courses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + instructorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Testcontainers Mastery",
                                "description", "End-to-end Oracle + Redis course",
                                "level", "ADVANCED",
                                "tags", new String[]{"java", "oracle", "redis"}
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long courseId = extractId(courseRes);

        MvcResult lessonRes = mockMvc.perform(post("/api/v1/courses/{id}/lessons", courseId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + instructorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Oracle & Redis Integration",
                                "content", "Protected lesson content for enrolled students only.",
                                "orderIndex", 1,
                                "durationMinutes", 45
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long lessonId = extractId(lessonRes);

        mockMvc.perform(patch("/api/v1/courses/{id}/publish", courseId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + instructorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        // Verify unenrolled student gets redacted lesson content AND Redis cache is populated
        mockMvc.perform(get("/api/v1/courses/{id}", courseId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lessons[0].title").value("Oracle & Redis Integration"))
                .andExpect(jsonPath("$.data.lessons[0].content").doesNotExist());
        assertThat(stringRedisTemplate.hasKey("courses::" + courseId)).isTrue();

        // 5. Admin opens a cohort; student enrolls
        MvcResult cohortRes = mockMvc.perform(post("/api/v1/admin/cohorts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "courseId", courseId,
                                "name", "Spring 2027 Cohort",
                                "startDate", LocalDate.now().plusDays(1).toString(),
                                "endDate", LocalDate.now().plusMonths(3).toString(),
                                "capacity", 20
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long cohortId = extractId(cohortRes);

        MvcResult enrollRes = mockMvc.perform(post("/api/v1/cohorts/{id}/enrollments", cohortId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andReturn();
        long enrollmentId = extractId(enrollRes);

        // Now enrolled student sees full lesson content from the shared Redis cache!
        mockMvc.perform(get("/api/v1/courses/{id}", courseId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lessons[0].content").value("Protected lesson content for enrolled students only."));

        // 6. Admin starts cohort (OPEN -> IN_PROGRESS), then student completes lesson
        mockMvc.perform(patch("/api/v1/admin/cohorts/{id}/status", cohortId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "IN_PROGRESS"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));

        mockMvc.perform(post("/api/v1/enrollments/{id}/lessons/{lessonId}/complete", enrollmentId, lessonId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enrollmentId").value(enrollmentId))
                .andExpect(jsonPath("$.data.lessonId").value(lessonId))
                .andExpect(jsonPath("$.data.completedAt").exists());

        // 7. Instructor creates assignment, student submits, instructor grades
        MvcResult assignmentRes = mockMvc.perform(post("/api/v1/cohorts/{id}/assignments", cohortId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + instructorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Final Lab",
                                "description", "Implement Testcontainers IT",
                                "maxScore", 100,
                                "dueAt", LocalDateTime.now().plusDays(7).toString(),
                                "latePolicy", "REJECT_LATE"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long assignmentId = extractId(assignmentRes);

        MvcResult submissionRes = mockMvc.perform(post("/api/v1/assignments/{id}/submissions", assignmentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "My complete Oracle + Redis solution"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long submissionId = extractId(submissionRes);

        mockMvc.perform(put("/api/v1/submissions/{id}/grade", submissionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + instructorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "score", 92.5,
                                "feedback", "Excellent real-container verification"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.finalScore").value(92.5));

        // 8. Admin closes cohort -> PASSED + Certificate issued
        mockMvc.perform(post("/api/v1/admin/cohorts/{id}/close", cohortId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.passedCount").value(1))
                .andExpect(jsonPath("$.data.certificatesIssued").value(1));

        // Verify regrading after completion is rejected with 409 COHORT_ALREADY_COMPLETED
        mockMvc.perform(put("/api/v1/submissions/{id}/grade", submissionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + instructorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "score", 50.0,
                                "feedback", "Too late"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COHORT_ALREADY_COMPLETED"));

        // 9. Public certificate verification (no auth header required)
        String verificationCode = certificateRepository.findAll().get(0).getVerificationCode();
        mockMvc.perform(get("/api/v1/certificates/verify/{code}", verificationCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.studentName").value("Journey Student"))
                .andExpect(jsonPath("$.data.courseTitle").value("Testcontainers Mastery"))
                .andExpect(jsonPath("$.data.finalGrade").value(92.5));
    }

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return root.path("data").path("accessToken").asText();
    }

    private long extractId(MvcResult result) throws Exception {
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return root.path("data").path("id").asLong();
    }

    private void flushRedis() {
        try {
            stringRedisTemplate.execute((RedisConnection connection) -> {
                connection.serverCommands().flushDb();
                return null;
            });
        } catch (Exception ignored) {
        }
    }
}
