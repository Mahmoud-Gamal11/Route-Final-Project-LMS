package com.route.notification.notification;

import com.route.notification.notification.entity.Notification;
import com.route.notification.notification.entity.NotificationType;
import com.route.notification.notification.repository.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InternalNotificationControllerTest {

    private static final String ENDPOINT = "/internal/notifications";
    private static final String VALID_KEY = "test-internal-key";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NotificationRepository notificationRepository;

    @BeforeEach
    void setUp() {
        notificationRepository.deleteAll();
    }

    @Test
    void missingInternalKeyReturns401() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SUBMISSION_GRADED\",\"userId\":20,\"assignmentTitle\":\"A1\",\"finalScore\":90.00}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_INTERNAL_KEY"));

        assertThat(notificationRepository.count()).isZero();
    }

    @Test
    void invalidInternalKeyReturns401() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .header("X-Internal-Key", "wrong-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SUBMISSION_GRADED\",\"userId\":20,\"assignmentTitle\":\"A1\",\"finalScore\":90.00}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_INTERNAL_KEY"));

        assertThat(notificationRepository.count()).isZero();
    }

    @Test
    void enrollmentConfirmedWireEventPersistsNotificationAndReturns201() throws Exception {
        String payload = """
                {
                  "type": "ENROLLMENT_CONFIRMED",
                  "userId": 20,
                  "courseTitle": "Spring Boot Mastery",
                  "cohortName": "Feb 2027"
                }
                """;

        mockMvc.perform(post(ENDPOINT)
                        .header("X-Internal-Key", VALID_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("ENROLLMENT_CONFIRMED"))
                .andExpect(jsonPath("$.title").value("Enrollment Confirmed"))
                .andExpect(jsonPath("$.read").value(false));

        List<Notification> saved = notificationRepository.findAll();
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getUserId()).isEqualTo(20L);
        assertThat(saved.get(0).getType()).isEqualTo(NotificationType.ENROLLMENT_CONFIRMED);
        assertThat(saved.get(0).getMessage()).contains("Spring Boot Mastery").contains("Feb 2027");
    }

    @Test
    void submissionGradedWireEventPersistsNotificationAndReturns201() throws Exception {
        String payload = """
                {
                  "type": "SUBMISSION_GRADED",
                  "userId": 21,
                  "assignmentTitle": "Spring Security Task",
                  "finalScore": 81.5
                }
                """;

        mockMvc.perform(post(ENDPOINT)
                        .header("X-Internal-Key", VALID_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("SUBMISSION_GRADED"))
                .andExpect(jsonPath("$.title").value("Submission Graded"))
                .andExpect(jsonPath("$.read").value(false));

        List<Notification> saved = notificationRepository.findAll();
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getUserId()).isEqualTo(21L);
        assertThat(saved.get(0).getMessage()).contains("Spring Security Task").contains("81.50");
    }

    @Test
    void certificateIssuedWireEventPersistsNotificationAndReturns201() throws Exception {
        String payload = """
                {
                  "type": "CERTIFICATE_ISSUED",
                  "userId": 22,
                  "courseTitle": "Java 21 Deep Dive",
                  "verificationCode": "ABCD1234"
                }
                """;

        mockMvc.perform(post(ENDPOINT)
                        .header("X-Internal-Key", VALID_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CERTIFICATE_ISSUED"))
                .andExpect(jsonPath("$.title").value("Certificate Issued"));

        List<Notification> saved = notificationRepository.findAll();
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getUserId()).isEqualTo(22L);
        assertThat(saved.get(0).getMessage()).contains("Java 21 Deep Dive").contains("ABCD1234");
    }

    @Test
    void invalidPayloadReturns400AndDoesNotPersist() throws Exception {
        String missingFields = """
                {
                  "type": "SUBMISSION_GRADED",
                  "userId": null,
                  "assignmentTitle": "",
                  "finalScore": null
                }
                """;
        String unknownType = """
                {
                  "type": "UNKNOWN_EVENT",
                  "userId": 20
                }
                """;

        mockMvc.perform(post(ENDPOINT)
                        .header("X-Internal-Key", VALID_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(missingFields))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post(ENDPOINT)
                        .header("X-Internal-Key", VALID_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(unknownType))
                .andExpect(status().isBadRequest());

        assertThat(notificationRepository.count()).isZero();
    }
}
