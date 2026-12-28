package com.route.lms.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.certificate.entity.Certificate;
import com.route.lms.certificate.event.CertificateIssued;
import com.route.lms.certificate.repository.CertificateRepository;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.enrollment.event.EnrollmentConfirmed;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.notification.client.NotificationClient;
import com.route.lms.progress.repository.LessonProgressRepository;
import com.route.lms.submission.event.SubmissionGraded;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.tag.repository.TagRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql(scripts = "/sql/cohort-report-view-h2.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class FullJourneyIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserRepository userRepository;
    @Autowired private TagRepository tagRepository;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private LessonProgressRepository lessonProgressRepository;
    @Autowired private AssignmentRepository assignmentRepository;
    @Autowired private SubmissionRepository submissionRepository;
    @Autowired private CertificateRepository certificateRepository;

    @MockitoBean
    private NotificationClient notificationClient;

    private String adminEmail;
    private String instructorEmail;
    private String studentEmail;
    private String rawPassword;

    @BeforeEach
    void setUp() {
        reset(notificationClient);
        when(notificationClient.sendEnrollmentConfirmedAsync(any(EnrollmentConfirmed.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        when(notificationClient.sendSubmissionGradedAsync(any(SubmissionGraded.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        when(notificationClient.sendCertificateIssuedAsync(any(CertificateIssued.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        long suffix = System.nanoTime();
        rawPassword = "StrongPassword123";
        adminEmail = "admin-journey-" + suffix + "@route.com";
        instructorEmail = "inst-journey-" + suffix + "@route.com";
        studentEmail = "stud-journey-" + suffix + "@route.com";

        saveUser("Journey Admin", adminEmail, Role.ADMIN);
        saveUser("Journey Instructor", instructorEmail, Role.INSTRUCTOR);
    }

    @AfterEach
    void tearDown() {
        certificateRepository.deleteAll();
        submissionRepository.deleteAll();
        assignmentRepository.deleteAll();
        lessonProgressRepository.deleteAll();
        enrollmentRepository.deleteAll();
        cohortRepository.deleteAll();
        lessonRepository.deleteAll();
        courseRepository.deleteAll();
        tagRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void completeBusinessJourneyFromRegisterToCohortReportSucceedsEndToEnd() throws Exception {
        // 1. Register STUDENT
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Journey Student",
                                  "email": "%s",
                                  "password": "%s",
                                  "phone": "01012345678"
                                }
                                """.formatted(studentEmail, rawPassword)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.role").value("STUDENT"));

        // 2. Authenticate STUDENT, INSTRUCTOR, ADMIN via JWT login
        String studentJwt = loginAndGetToken(studentEmail, rawPassword);
        String instructorJwt = loginAndGetToken(instructorEmail, rawPassword);
        String adminJwt = loginAndGetToken(adminEmail, rawPassword);

        // 3. Instructor creates course
        long courseId = postAndExtractId("/api/v1/courses", instructorJwt, """
                {
                  "title": "Full Journey Spring Boot %d",
                  "description": "Complete end-to-end backend course",
                  "level": "INTERMEDIATE",
                  "tags": ["java", "spring"]
                }
                """.formatted(System.nanoTime()));

        // 4. Instructor adds 2 lessons
        long lesson1Id = postAndExtractId("/api/v1/courses/" + courseId + "/lessons", instructorJwt, """
                {"title": "Lesson 1", "content": "Intro", "orderIndex": 1, "durationMinutes": 30}
                """);
        long lesson2Id = postAndExtractId("/api/v1/courses/" + courseId + "/lessons", instructorJwt, """
                {"title": "Lesson 2", "content": "Deep Dive", "orderIndex": 2, "durationMinutes": 45}
                """);

        // 5. Instructor publishes course
        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + instructorJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        // 6. Admin opens cohort
        long cohortId = postAndExtractId("/api/v1/admin/cohorts", adminJwt, """
                {
                  "courseId": %d,
                  "name": "Journey Cohort 2027",
                  "startDate": "2027-02-01",
                  "endDate": "2027-05-01",
                  "capacity": 20
                }
                """.formatted(courseId));

        // 7. Student enrolls + EnrollmentConfirmed notification dispatched AFTER_COMMIT
        long enrollmentId = postAndExtractId("/api/v1/cohorts/" + cohortId + "/enrollments", studentJwt, "{}");
        verify(notificationClient, times(1)).sendEnrollmentConfirmedAsync(any(EnrollmentConfirmed.class));

        // 8. Admin moves cohort to IN_PROGRESS
        mockMvc.perform(patch("/api/v1/admin/cohorts/" + cohortId + "/status")
                        .header("Authorization", "Bearer " + adminJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));

        // 9. Student completes both lessons (idempotently) & verifies 100% progress
        mockMvc.perform(post("/api/v1/enrollments/" + enrollmentId + "/lessons/" + lesson1Id + "/complete")
                        .header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/enrollments/" + enrollmentId + "/lessons/" + lesson2Id + "/complete")
                        .header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/enrollments/me")
                        .header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].progressPercentage").value(100));

        // 10. Instructor creates assignment (future deadline -> on-time submission)
        long assignmentId = postAndExtractId("/api/v1/cohorts/" + cohortId + "/assignments", instructorJwt, """
                {
                  "title": "Capstone Project",
                  "description": "Build Route LMS",
                  "maxScore": 100,
                  "dueAt": "2030-05-01T23:59:00",
                  "latePolicy": "FIXED_PENALTY",
                  "penaltyPercent": 10
                }
                """);

        // 11. Student submits assignment
        long submissionId = postAndExtractId("/api/v1/assignments/" + assignmentId + "/submissions", studentJwt, """
                {"content": "https://github.com/student/route-lms-solution"}
                """);

        // 12. Instructor grades submission -> verifies finalScore & SubmissionGraded notification
        mockMvc.perform(put("/api/v1/submissions/" + submissionId + "/grade")
                        .header("Authorization", "Bearer " + instructorJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"score": 90.00, "feedback": "Excellent architecture"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.finalScore").value(90.0))
                .andExpect(jsonPath("$.data.status").value("GRADED"));
        verify(notificationClient, times(1)).sendSubmissionGradedAsync(any(SubmissionGraded.class));

        // 13. Admin closes cohort -> PASSED + Certificate + CertificateIssued notification
        mockMvc.perform(post("/api/v1/admin/cohorts/" + cohortId + "/close")
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.passedCount").value(1))
                .andExpect(jsonPath("$.data.certificatesIssued").value(1));
        verify(notificationClient, times(1)).sendCertificateIssuedAsync(any(CertificateIssued.class));

        // 14. Public certificate verification (NO JWT)
        List<Certificate> certs = certificateRepository.findAll();
        assertThat(certs).hasSize(1);
        String verificationCode = certs.get(0).getVerificationCode();

        mockMvc.perform(get("/api/v1/certificates/verify/" + verificationCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.studentName").value("Journey Student"))
                .andExpect(jsonPath("$.data.finalGrade").value(90.0));

        // 15. Cohort leaderboard (Student JWT)
        mockMvc.perform(get("/api/v1/cohorts/" + cohortId + "/leaderboard")
                        .header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].rank").value(1))
                .andExpect(jsonPath("$.data[0].studentName").value("Journey Student"))
                .andExpect(jsonPath("$.data[0].finalGrade").value(90.0));

        // 16. Admin JDBC Cohort Report (real SQL against H2 cohort_report_view)
        mockMvc.perform(get("/api/v1/admin/reports/cohorts")
                        .param("minEnrollments", "1")
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].cohortId").value(cohortId))
                .andExpect(jsonPath("$.data[0].enrolledCount").value(1))
                .andExpect(jsonPath("$.data[0].passedCount").value(1))
                .andExpect(jsonPath("$.data[0].averageFinalGrade").value(90.0));
    }

    @Test
    void enrollmentStillSucceedsWhenNotificationServiceFails() throws Exception {
        when(notificationClient.sendEnrollmentConfirmedAsync(any(EnrollmentConfirmed.class)))
                .thenThrow(new RuntimeException("notification-service unreachable"));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Resilient Student",
                                  "email": "%s",
                                  "password": "%s",
                                  "phone": "01012345678"
                                }
                                """.formatted(studentEmail, rawPassword)))
                .andExpect(status().isCreated());

        String studentJwt = loginAndGetToken(studentEmail, rawPassword);
        String instructorJwt = loginAndGetToken(instructorEmail, rawPassword);
        String adminJwt = loginAndGetToken(adminEmail, rawPassword);

        long courseId = postAndExtractId("/api/v1/courses", instructorJwt, """
                {"title": "Resilience Course %d", "description": "Desc", "level": "BEGINNER", "tags": ["java"]}
                """.formatted(System.nanoTime()));
        postAndExtractId("/api/v1/courses/" + courseId + "/lessons", instructorJwt, """
                {"title": "L1", "content": "C1", "orderIndex": 1, "durationMinutes": 15}
                """);
        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/publish")
                        .header("Authorization", "Bearer " + instructorJwt))
                .andExpect(status().isOk());

        long cohortId = postAndExtractId("/api/v1/admin/cohorts", adminJwt, """
                {"courseId": %d, "name": "Resilience Cohort", "startDate": "2027-02-01", "endDate": "2027-05-01", "capacity": 10}
                """.formatted(courseId));

        long enrollmentId = postAndExtractId("/api/v1/cohorts/" + cohortId + "/enrollments", studentJwt, "{}");

        assertThat(enrollmentRepository.findById(enrollmentId)).isPresent();
        verify(notificationClient, times(1)).sendEnrollmentConfirmedAsync(any(EnrollmentConfirmed.class));
    }

    private String loginAndGetToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return root.path("data").path("accessToken").asText();
    }

    private long postAndExtractId(String path, String jwt, String jsonBody) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonBody))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return root.path("data").path("id").asLong();
    }

    private void saveUser(String fullName, String email, Role role) {
        User u = new User();
        u.setFullName(fullName);
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode(rawPassword));
        u.setRole(role);
        userRepository.saveAndFlush(u);
    }
}
