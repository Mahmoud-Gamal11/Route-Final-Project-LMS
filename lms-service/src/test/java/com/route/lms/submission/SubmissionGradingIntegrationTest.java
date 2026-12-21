package com.route.lms.submission;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.notification.client.NotificationClient;
import com.route.lms.submission.dto.GradeSubmissionRequest;
import com.route.lms.submission.dto.SubmissionResponse;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;
import com.route.lms.submission.event.SubmissionGraded;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.submission.service.SubmissionService;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class SubmissionGradingIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private AssignmentRepository assignmentRepository;
    @Autowired private SubmissionRepository submissionRepository;
    @Autowired private SubmissionService submissionService;
    @Autowired private ApplicationEventPublisher eventPublisher;
    @Autowired private PlatformTransactionManager transactionManager;

    @MockitoBean
    private NotificationClient notificationClient;

    private String instructorEmail;
    private Long submissionId;

    @BeforeEach
    void setUp() {
        reset(notificationClient);
        when(notificationClient.sendSubmissionGradedAsync(any(SubmissionGraded.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        long suffix = System.nanoTime();
        instructorEmail = "inst-grade-" + suffix + "@route.com";

        User instructor = new User();
        instructor.setFullName("Grading Instructor");
        instructor.setEmail(instructorEmail);
        instructor.setPassword("hashed-pass");
        instructor.setRole(Role.INSTRUCTOR);
        instructor = userRepository.saveAndFlush(instructor);

        User student = new User();
        student.setFullName("Grading Student");
        student.setEmail("stud-grade-" + suffix + "@route.com");
        student.setPassword("hashed-pass");
        student.setRole(Role.STUDENT);
        student = userRepository.saveAndFlush(student);

        Course course = new Course();
        course.setTitle("Grading Integration Course " + suffix);
        course.setDescription("Integration test course");
        course.setLevel(CourseLevel.INTERMEDIATE);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(instructor);
        course = courseRepository.saveAndFlush(course);

        Cohort cohort = new Cohort();
        cohort.setCourse(course);
        cohort.setName("Cohort Grading " + suffix);
        cohort.setStartDate(LocalDate.of(2027, 1, 1));
        cohort.setEndDate(LocalDate.of(2027, 6, 1));
        cohort.setCapacity(30);
        cohort.setStatus(CohortStatus.IN_PROGRESS);
        cohort = cohortRepository.saveAndFlush(cohort);

        Assignment assignment = new Assignment();
        assignment.setCohort(cohort);
        assignment.setTitle("Grading Assignment");
        assignment.setDescription("Full NUMBER(10) grading test");
        assignment.setMaxScore(9_999_999_999L);
        assignment.setDueAt(LocalDateTime.of(2027, 3, 1, 23, 59));
        assignment.setLatePolicy(LatePolicy.FIXED_PENALTY);
        assignment.setPenaltyPercent(10);
        assignment = assignmentRepository.saveAndFlush(assignment);

        Submission submission = new Submission();
        submission.setAssignment(assignment);
        submission.setStudent(student);
        submission.setContent("Late submission body");
        submission.setSubmittedAt(LocalDateTime.of(2027, 3, 2, 10, 0));
        submission.setLate(true);
        submission.setStatus(SubmissionStatus.SUBMITTED);
        submissionId = submissionRepository.saveAndFlush(submission).getId();
    }

    @AfterEach
    void tearDown() {
        submissionRepository.deleteAll();
        assignmentRepository.deleteAll();
        cohortRepository.deleteAll();
        courseRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void gradingPersistsScoreFinalScoreFeedbackStatusAndDispatchesAfterCommit() {
        SubmissionResponse response = submissionService.gradeSubmission(
                submissionId,
                new GradeSubmissionRequest(new BigDecimal("9999999999.00"), "Excellent work"),
                instructorEmail
        );

        assertThat(response.score()).isEqualByComparingTo("9999999999.00");
        assertThat(response.finalScore()).isEqualByComparingTo("8999999999.10");
        assertThat(response.feedback()).isEqualTo("Excellent work");
        assertThat(response.status()).isEqualTo(SubmissionStatus.GRADED);

        Submission reloaded = submissionRepository.findByIdWithDetails(submissionId).orElseThrow();
        assertThat(reloaded.getScore()).isEqualByComparingTo("9999999999.00");
        assertThat(reloaded.getFinalScore()).isEqualByComparingTo("8999999999.10");
        assertThat(reloaded.getFeedback()).isEqualTo("Excellent work");
        assertThat(reloaded.getStatus()).isEqualTo(SubmissionStatus.GRADED);

        verify(notificationClient).sendSubmissionGradedAsync(any(SubmissionGraded.class));
    }

    @Test
    void notificationClientFailureDoesNotRollBackCommittedGrade() {
        when(notificationClient.sendSubmissionGradedAsync(any(SubmissionGraded.class)))
                .thenThrow(new RuntimeException("notification-service down"));

        SubmissionResponse response = submissionService.gradeSubmission(
                submissionId,
                new GradeSubmissionRequest(new BigDecimal("100.00"), "Still saved"),
                instructorEmail
        );

        assertThat(response.status()).isEqualTo(SubmissionStatus.GRADED);
        Submission reloaded = submissionRepository.findByIdWithDetails(submissionId).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(SubmissionStatus.GRADED);
        assertThat(reloaded.getFinalScore()).isEqualByComparingTo("90.00");
    }

    @Test
    void rolledBackTransactionNeverDispatchesNotification() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            eventPublisher.publishEvent(new SubmissionGraded(
                    submissionId, 1L, 1L, "Grading Assignment", new BigDecimal("80.00")
            ));
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(notificationClient);
    }
}
