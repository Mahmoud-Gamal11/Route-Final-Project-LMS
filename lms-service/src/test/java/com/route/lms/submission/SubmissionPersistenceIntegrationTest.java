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
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SubmissionPersistenceIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private AssignmentRepository assignmentRepository;
    @Autowired private SubmissionRepository submissionRepository;

    private User student;
    private Assignment highMaxScoreAssignment;

    @BeforeEach
    void setUp() {
        User instructor = new User();
        instructor.setFullName("Instructor Precision");
        instructor.setEmail("inst-precision@route.com");
        instructor.setPassword("hashed-pass");
        instructor.setRole(Role.INSTRUCTOR);
        instructor = userRepository.saveAndFlush(instructor);

        student = new User();
        student.setFullName("Student Precision");
        student.setEmail("student-precision@route.com");
        student.setPassword("hashed-pass");
        student.setRole(Role.STUDENT);
        student = userRepository.saveAndFlush(student);

        Course course = new Course();
        course.setTitle("Precision Audit Course " + System.nanoTime());
        course.setDescription("Verifies score precision and unique submission constraint");
        course.setLevel(CourseLevel.ADVANCED);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(instructor);
        course = courseRepository.saveAndFlush(course);

        Cohort cohort = new Cohort();
        cohort.setCourse(course);
        cohort.setName("Cohort Precision");
        cohort.setStartDate(LocalDate.of(2027, 1, 1));
        cohort.setEndDate(LocalDate.of(2027, 6, 1));
        cohort.setCapacity(30);
        cohort.setStatus(CohortStatus.IN_PROGRESS);
        cohort = cohortRepository.saveAndFlush(cohort);

        highMaxScoreAssignment = new Assignment();
        highMaxScoreAssignment.setCohort(cohort);
        highMaxScoreAssignment.setTitle("High MaxScore Assignment");
        highMaxScoreAssignment.setDescription("Supports maxScore > 999");
        highMaxScoreAssignment.setMaxScore(10000);
        highMaxScoreAssignment.setDueAt(LocalDateTime.of(2027, 3, 1, 23, 59));
        highMaxScoreAssignment.setLatePolicy(LatePolicy.FIXED_PENALTY);
        highMaxScoreAssignment.setPenaltyPercent(10);
        highMaxScoreAssignment = assignmentRepository.saveAndFlush(highMaxScoreAssignment);
    }

    @Test
    void scoreAndFinalScorePersistValuesAbove999Point99AndPreserveContentVerbatim() {
        String exactContent = "  line 1\n    indented line 2\n  ";
        Submission submission = new Submission();
        submission.setAssignment(highMaxScoreAssignment);
        submission.setStudent(student);
        submission.setContent(exactContent);
        submission.setSubmittedAt(LocalDateTime.of(2027, 3, 1, 12, 0));
        submission.setLate(false);
        submission.setScore(new BigDecimal("10000.00"));
        submission.setFinalScore(new BigDecimal("9000.50"));
        submission.setStatus(SubmissionStatus.GRADED);

        Submission saved = submissionRepository.saveAndFlush(submission);
        Submission reloaded = submissionRepository.findByIdWithDetails(saved.getId()).orElseThrow();

        assertThat(reloaded.getScore()).isEqualByComparingTo("10000.00");
        assertThat(reloaded.getFinalScore()).isEqualByComparingTo("9000.50");
        assertThat(reloaded.getContent()).isEqualTo(exactContent);
    }

    @Test
    void uniqueConstraintRejectsDuplicateAssignmentAndStudentAtDatabaseLevel() {
        Submission first = new Submission();
        first.setAssignment(highMaxScoreAssignment);
        first.setStudent(student);
        first.setContent("First attempt");
        first.setSubmittedAt(LocalDateTime.of(2027, 3, 1, 12, 0));
        first.setLate(false);
        first.setStatus(SubmissionStatus.SUBMITTED);
        submissionRepository.saveAndFlush(first);

        Submission duplicate = new Submission();
        duplicate.setAssignment(highMaxScoreAssignment);
        duplicate.setStudent(student);
        duplicate.setContent("Duplicate attempt");
        duplicate.setSubmittedAt(LocalDateTime.of(2027, 3, 1, 12, 5));
        duplicate.setLate(false);
        duplicate.setStatus(SubmissionStatus.SUBMITTED);

        assertThatThrownBy(() -> submissionRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
