package com.route.lms.submission;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.notification.client.NotificationClient;
import com.route.lms.submission.dto.GradeSubmissionRequest;
import com.route.lms.submission.dto.SubmissionResponse;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class SubmissionRegradingGuardIntegrationTest {

    @Autowired private SubmissionService submissionService;
    @Autowired private SubmissionRepository submissionRepository;
    @Autowired private AssignmentRepository assignmentRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private UserRepository userRepository;

    @MockitoBean private NotificationClient notificationClient;

    private String instructorEmail;
    private Cohort openCohort;
    private Cohort completedCohort;
    private Submission openSubmission;
    private Submission completedSubmission;

    @BeforeEach
    void setUp() {
        cleanDb();
        instructorEmail = "regrade-inst@route.com";
        User instructor = saveUser("Instructor", instructorEmail, Role.INSTRUCTOR);
        User student = saveUser("Student", "regrade-student@route.com", Role.STUDENT);

        Course course = new Course();
        course.setTitle("Regrading Guard Course");
        course.setDescription("Desc");
        course.setLevel(CourseLevel.INTERMEDIATE);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(instructor);
        course = courseRepository.saveAndFlush(course);

        openCohort = saveCohort(course, "Open Cohort", CohortStatus.OPEN);
        completedCohort = saveCohort(course, "Completed Cohort", CohortStatus.COMPLETED);

        Assignment openAssignment = saveAssignment(openCohort, "Open HW");
        Assignment completedAssignment = saveAssignment(completedCohort, "Completed HW");

        openSubmission = saveSubmission(openAssignment, student, new BigDecimal("70.00"), SubmissionStatus.SUBMITTED);
        completedSubmission = saveSubmission(completedAssignment, student, new BigDecimal("85.00"), SubmissionStatus.GRADED);
    }

    @AfterEach
    void tearDown() {
        cleanDb();
    }

    @Test
    void gradingAndRegradingInOpenCohortSucceed() {
        SubmissionResponse graded = submissionService.gradeSubmission(
                openSubmission.getId(), new GradeSubmissionRequest(new BigDecimal("80.00"), "Good"), instructorEmail);
        assertThat(graded.finalScore()).isEqualByComparingTo("80.00");

        SubmissionResponse regraded = submissionService.gradeSubmission(
                openSubmission.getId(), new GradeSubmissionRequest(new BigDecimal("90.00"), "Updated"), instructorEmail);
        assertThat(regraded.finalScore()).isEqualByComparingTo("90.00");
    }

    @Test
    void gradingOrRegradingInCompletedCohortReturns409AndPreservesScore() {
        assertThatThrownBy(() -> submissionService.gradeSubmission(
                completedSubmission.getId(),
                new GradeSubmissionRequest(new BigDecimal("50.00"), "Attempted regrade"),
                instructorEmail
        ))
                .isInstanceOf(ConflictException.class)
                .satisfies(ex -> assertThat(((ConflictException) ex).getCode()).isEqualTo("COHORT_ALREADY_COMPLETED"));

        Submission reloaded = submissionRepository.findById(completedSubmission.getId()).orElseThrow();
        assertThat(reloaded.getScore()).isEqualByComparingTo("85.00");
        assertThat(reloaded.getFinalScore()).isEqualByComparingTo("85.00");
        assertThat(reloaded.getStatus()).isEqualTo(SubmissionStatus.GRADED);
    }

    private void cleanDb() {
        submissionRepository.deleteAll();
        assignmentRepository.deleteAll();
        cohortRepository.deleteAll();
        courseRepository.deleteAll();
        userRepository.deleteAll();
    }

    private User saveUser(String name, String email, Role role) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setPassword("hashed");
        u.setRole(role);
        return userRepository.saveAndFlush(u);
    }

    private Cohort saveCohort(Course course, String name, CohortStatus status) {
        Cohort c = new Cohort();
        c.setCourse(course);
        c.setName(name);
        c.setStartDate(LocalDate.of(2027, 1, 1));
        c.setEndDate(LocalDate.of(2027, 6, 1));
        c.setCapacity(25);
        c.setStatus(status);
        return cohortRepository.saveAndFlush(c);
    }

    private Assignment saveAssignment(Cohort cohort, String title) {
        Assignment a = new Assignment();
        a.setCohort(cohort);
        a.setTitle(title);
        a.setDescription("Desc");
        a.setMaxScore(100L);
        a.setDueAt(LocalDateTime.of(2027, 5, 1, 23, 59));
        a.setLatePolicy(LatePolicy.REJECT_LATE);
        return assignmentRepository.saveAndFlush(a);
    }

    private Submission saveSubmission(Assignment assignment, User student, BigDecimal score, SubmissionStatus status) {
        Submission s = new Submission();
        s.setAssignment(assignment);
        s.setStudent(student);
        s.setContent("Work");
        s.setSubmittedAt(LocalDateTime.of(2027, 4, 20, 12, 0));
        s.setLate(false);
        s.setScore(score);
        s.setFinalScore(score);
        s.setStatus(status);
        return submissionRepository.saveAndFlush(s);
    }
}
