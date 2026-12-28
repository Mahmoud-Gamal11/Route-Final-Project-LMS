package com.route.lms.cohort;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.certificate.dto.CertificateVerificationResponse;
import com.route.lms.certificate.entity.Certificate;
import com.route.lms.certificate.event.CertificateIssued;
import com.route.lms.certificate.repository.CertificateRepository;
import com.route.lms.certificate.service.CertificateService;
import com.route.lms.certificate.service.VerificationCodeGenerator;
import com.route.lms.cohort.dto.CohortClosureResponse;
import com.route.lms.cohort.dto.LeaderboardEntryResponse;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.cohort.service.CohortClosureService;
import com.route.lms.cohort.service.CohortLeaderboardService;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.notification.client.NotificationClient;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class CohortClosureAtomicityIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private AssignmentRepository assignmentRepository;
    @Autowired private SubmissionRepository submissionRepository;
    @Autowired private CertificateRepository certificateRepository;
    @Autowired private CohortClosureService cohortClosureService;
    @Autowired private CertificateService certificateService;
    @Autowired private CohortLeaderboardService cohortLeaderboardService;

    @MockitoBean
    private NotificationClient notificationClient;

    @MockitoSpyBean
    private VerificationCodeGenerator verificationCodeGenerator;

    private Long cohortId;
    private Long passedEnrollmentId;
    private Long failedEnrollmentId;
    private Long withdrawnEnrollmentId;
    private Long passedStudentId;
    private String instructorEmail;
    private String courseTitle;

    @BeforeEach
    void setUp() {
        reset(notificationClient, verificationCodeGenerator);
        when(notificationClient.sendCertificateIssuedAsync(any(CertificateIssued.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        long suffix = System.nanoTime();
        instructorEmail = "inst-close-" + suffix + "@route.com";
        courseTitle = "Cohort Closure Course " + suffix;

        User instructor = saveUser("Closure Instructor", instructorEmail, Role.INSTRUCTOR);
        User passedStudent = saveUser("Ahmed Passed", "pass-" + suffix + "@route.com", Role.STUDENT);
        User failedStudent = saveUser("Mona Failed", "fail-" + suffix + "@route.com", Role.STUDENT);
        User withdrawnStudent = saveUser("Ziad Withdrawn", "withdrawn-" + suffix + "@route.com", Role.STUDENT);
        passedStudentId = passedStudent.getId();

        Course course = new Course();
        course.setTitle(courseTitle);
        course.setDescription("Phase 9 integration test course");
        course.setLevel(CourseLevel.ADVANCED);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(instructor);
        course = courseRepository.saveAndFlush(course);

        Cohort cohort = new Cohort();
        cohort.setCourse(course);
        cohort.setName("Closure Cohort " + suffix);
        cohort.setStartDate(LocalDate.of(2027, 1, 1));
        cohort.setEndDate(LocalDate.of(2027, 4, 1));
        cohort.setCapacity(30);
        cohort.setStatus(CohortStatus.IN_PROGRESS);
        cohort = cohortRepository.saveAndFlush(cohort);
        cohortId = cohort.getId();

        passedEnrollmentId = saveEnrollment(passedStudent, cohort, EnrollmentStatus.ACTIVE).getId();
        failedEnrollmentId = saveEnrollment(failedStudent, cohort, EnrollmentStatus.ACTIVE).getId();
        withdrawnEnrollmentId = saveEnrollment(withdrawnStudent, cohort, EnrollmentStatus.WITHDRAWN).getId();

        Assignment assignment = new Assignment();
        assignment.setCohort(cohort);
        assignment.setTitle("Final Project");
        assignment.setDescription("Capstone project");
        assignment.setMaxScore(100L);
        assignment.setDueAt(LocalDateTime.of(2027, 3, 20, 23, 59));
        assignment.setLatePolicy(LatePolicy.REJECT_LATE);
        assignment = assignmentRepository.saveAndFlush(assignment);

        saveGradedSubmission(assignment, passedStudent, "85.00");
        saveGradedSubmission(assignment, failedStudent, "40.00");
    }

    @AfterEach
    void tearDown() {
        certificateRepository.deleteAll();
        submissionRepository.deleteAll();
        assignmentRepository.deleteAll();
        enrollmentRepository.deleteAll();
        cohortRepository.deleteAll();
        courseRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void successfulClosureCommitsGradesCertificatesStatusAndDispatchesNotificationAfterCommit() {
        CohortClosureResponse response = cohortClosureService.closeCohort(cohortId);

        assertThat(response.status()).isEqualTo(CohortStatus.COMPLETED);
        assertThat(response.processedEnrollments()).isEqualTo(2);
        assertThat(response.passedCount()).isEqualTo(1);
        assertThat(response.failedCount()).isEqualTo(1);
        assertThat(response.certificatesIssued()).isEqualTo(1);

        Cohort reloadedCohort = cohortRepository.findById(cohortId).orElseThrow();
        assertThat(reloadedCohort.getStatus()).isEqualTo(CohortStatus.COMPLETED);

        Enrollment passed = enrollmentRepository.findById(passedEnrollmentId).orElseThrow();
        assertThat(passed.getStatus()).isEqualTo(EnrollmentStatus.PASSED);
        assertThat(passed.getFinalGrade()).isEqualByComparingTo("85.00");

        Enrollment failed = enrollmentRepository.findById(failedEnrollmentId).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(EnrollmentStatus.FAILED);
        assertThat(failed.getFinalGrade()).isEqualByComparingTo("40.00");

        Enrollment withdrawn = enrollmentRepository.findById(withdrawnEnrollmentId).orElseThrow();
        assertThat(withdrawn.getStatus()).isEqualTo(EnrollmentStatus.WITHDRAWN);
        assertThat(withdrawn.getFinalGrade()).isNull();

        List<Certificate> certificates = certificateRepository.findAll();
        assertThat(certificates).hasSize(1);
        Certificate cert = certificates.get(0);
        assertThat(cert.getVerificationCode()).matches("^[A-Z0-9]{8}$");
        assertThat(cert.getFinalGrade()).isEqualByComparingTo("85.00");

        CertificateVerificationResponse verified = certificateService.verifyCertificate(cert.getVerificationCode());
        assertThat(verified.studentName()).isEqualTo("Ahmed Passed");
        assertThat(verified.courseTitle()).isEqualTo(courseTitle);
        assertThat(verified.finalGrade()).isEqualByComparingTo("85.00");
        assertThat(verified.issuedAt()).isNotNull();

        List<LeaderboardEntryResponse> leaderboard = cohortLeaderboardService.getLeaderboard(cohortId, instructorEmail);
        assertThat(leaderboard).hasSize(2);
        assertThat(leaderboard.get(0).rank()).isEqualTo(1);
        assertThat(leaderboard.get(0).studentName()).isEqualTo("Ahmed Passed");
        assertThat(leaderboard.get(1).rank()).isEqualTo(2);
        assertThat(leaderboard.get(1).studentName()).isEqualTo("Mona Failed");

        ArgumentCaptor<CertificateIssued> eventCaptor = ArgumentCaptor.forClass(CertificateIssued.class);
        verify(notificationClient, times(1)).sendCertificateIssuedAsync(eventCaptor.capture());
        CertificateIssued sent = eventCaptor.getValue();
        assertThat(sent.studentId()).isEqualTo(passedStudentId);
        assertThat(sent.courseTitle()).isEqualTo(courseTitle);
        assertThat(sent.verificationCode()).isEqualTo(cert.getVerificationCode());
    }

    @Test
    void failureMidClosureRollsBackAllDatabaseChangesAndDispatchesZeroNotifications() {
        doThrow(new RuntimeException("Simulated certificate code generation failure"))
                .when(verificationCodeGenerator).generate();

        assertThatThrownBy(() -> cohortClosureService.closeCohort(cohortId))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Simulated certificate code generation failure");

        Cohort reloadedCohort = cohortRepository.findById(cohortId).orElseThrow();
        assertThat(reloadedCohort.getStatus()).isEqualTo(CohortStatus.IN_PROGRESS);

        Enrollment passed = enrollmentRepository.findById(passedEnrollmentId).orElseThrow();
        assertThat(passed.getStatus()).isEqualTo(EnrollmentStatus.ACTIVE);
        assertThat(passed.getFinalGrade()).isNull();

        Enrollment failed = enrollmentRepository.findById(failedEnrollmentId).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(EnrollmentStatus.ACTIVE);
        assertThat(failed.getFinalGrade()).isNull();

        Enrollment withdrawn = enrollmentRepository.findById(withdrawnEnrollmentId).orElseThrow();
        assertThat(withdrawn.getStatus()).isEqualTo(EnrollmentStatus.WITHDRAWN);
        assertThat(withdrawn.getFinalGrade()).isNull();

        assertThat(certificateRepository.count()).isZero();
        verifyNoInteractions(notificationClient);
    }

    @Test
    void notificationFailureAfterCommitDoesNotRollbackCommittedCohortClosure() {
        when(notificationClient.sendCertificateIssuedAsync(any(CertificateIssued.class)))
                .thenThrow(new RuntimeException("notification-service down"));

        CohortClosureResponse response = cohortClosureService.closeCohort(cohortId);

        assertThat(response.status()).isEqualTo(CohortStatus.COMPLETED);
        assertThat(cohortRepository.findById(cohortId).orElseThrow().getStatus()).isEqualTo(CohortStatus.COMPLETED);
        assertThat(certificateRepository.count()).isEqualTo(1);
    }

    private User saveUser(String fullName, String email, Role role) {
        User u = new User();
        u.setFullName(fullName);
        u.setEmail(email);
        u.setPassword("hashed-pass");
        u.setRole(role);
        return userRepository.saveAndFlush(u);
    }

    private Enrollment saveEnrollment(User student, Cohort cohort, EnrollmentStatus status) {
        Enrollment e = new Enrollment();
        e.setStudent(student);
        e.setCohort(cohort);
        e.setStatus(status);
        return enrollmentRepository.saveAndFlush(e);
    }

    private void saveGradedSubmission(Assignment assignment, User student, String finalScore) {
        Submission s = new Submission();
        s.setAssignment(assignment);
        s.setStudent(student);
        s.setContent("Submission content");
        s.setSubmittedAt(LocalDateTime.of(2027, 3, 19, 12, 0));
        s.setLate(false);
        s.setScore(new BigDecimal(finalScore));
        s.setFinalScore(new BigDecimal(finalScore));
        s.setStatus(SubmissionStatus.GRADED);
        submissionRepository.saveAndFlush(s);
    }
}
