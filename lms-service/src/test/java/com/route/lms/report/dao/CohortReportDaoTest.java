package com.route.lms.report.dao;

import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.report.dto.CohortReportResponse;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/sql/cohort-report-view-h2.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class CohortReportDaoTest {

    @Autowired private CohortReportDao cohortReportDao;
    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;

    private Cohort highAvgCohort;
    private Cohort exactBoundaryCohort;
    private Cohort nullAvgCohort;
    private Cohort belowThresholdWithWithdrawnCohort;
    private Cohort zeroEnrollmentCohort;

    @BeforeEach
    void setUp() {
        long suffix = System.nanoTime();
        User instructor = saveUser("Report Instructor", "rep-inst-" + suffix + "@route.com", Role.INSTRUCTOR);

        Course springCourse = saveCourse("Spring Boot Mastery " + suffix, instructor);
        Course javaCourse = saveCourse("Java Core " + suffix, instructor);

        // Cohort 1: 3 enrollments (2 PASSED 90 & 80, 1 FAILED 50) -> enrolled=3, passed=2, avg=73.33
        highAvgCohort = saveCohort(springCourse, "High Avg Cohort", CohortStatus.COMPLETED);
        saveEnrollment(saveStudent("s1-" + suffix), highAvgCohort, EnrollmentStatus.PASSED, new BigDecimal("90.00"));
        saveEnrollment(saveStudent("s2-" + suffix), highAvgCohort, EnrollmentStatus.PASSED, new BigDecimal("80.00"));
        saveEnrollment(saveStudent("s3-" + suffix), highAvgCohort, EnrollmentStatus.FAILED, new BigDecimal("50.00"));

        // Cohort 2: 2 enrollments (exact boundary for minEnrollments=2): 2 PASSED (95 & 85) -> enrolled=2, passed=2, avg=90.00
        exactBoundaryCohort = saveCohort(javaCourse, "Exact Boundary Cohort", CohortStatus.COMPLETED);
        saveEnrollment(saveStudent("s4-" + suffix), exactBoundaryCohort, EnrollmentStatus.PASSED, new BigDecimal("95.00"));
        saveEnrollment(saveStudent("s5-" + suffix), exactBoundaryCohort, EnrollmentStatus.PASSED, new BigDecimal("85.00"));

        // Cohort 3: 2 ACTIVE enrollments (unclosed -> NULL avg grade)
        nullAvgCohort = saveCohort(springCourse, "Unclosed Null Avg Cohort", CohortStatus.IN_PROGRESS);
        saveEnrollment(saveStudent("s6-" + suffix), nullAvgCohort, EnrollmentStatus.ACTIVE, null);
        saveEnrollment(saveStudent("s7-" + suffix), nullAvgCohort, EnrollmentStatus.ACTIVE, null);

        // Cohort 4: 1 ACTIVE + 2 WITHDRAWN -> enrolled_count=1 (WITHDRAWN must NOT count)
        belowThresholdWithWithdrawnCohort = saveCohort(javaCourse, "Withdrawn Heavy Cohort", CohortStatus.IN_PROGRESS);
        saveEnrollment(saveStudent("s8-" + suffix), belowThresholdWithWithdrawnCohort, EnrollmentStatus.ACTIVE, null);
        saveEnrollment(saveStudent("s9-" + suffix), belowThresholdWithWithdrawnCohort, EnrollmentStatus.WITHDRAWN, null);
        saveEnrollment(saveStudent("s10-" + suffix), belowThresholdWithWithdrawnCohort, EnrollmentStatus.WITHDRAWN, null);

        // Cohort 5: 0 enrollments
        zeroEnrollmentCohort = saveCohort(javaCourse, "Empty Cohort", CohortStatus.OPEN);
    }

    @AfterEach
    void tearDown() {
        enrollmentRepository.deleteAll();
        cohortRepository.deleteAll();
        courseRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void filtersByMinEnrollmentsExcludesWithdrawnSortsByAverageDescWithNullsLastAndMapsAllFields() {
        List<CohortReportResponse> rows = cohortReportDao.findCohortReports(2);

        assertThat(rows).hasSize(3);

        // Highest average grade first (90.00) — exact boundary (enrolledCount == 2)
        CohortReportResponse first = rows.get(0);
        assertThat(first.cohortId()).isEqualTo(exactBoundaryCohort.getId());
        assertThat(first.courseTitle()).isEqualTo(exactBoundaryCohort.getCourse().getTitle());
        assertThat(first.cohortName()).isEqualTo("Exact Boundary Cohort");
        assertThat(first.enrolledCount()).isEqualTo(2L);
        assertThat(first.passedCount()).isEqualTo(2L);
        assertThat(first.averageFinalGrade()).isEqualByComparingTo("90.00");

        // Second highest average grade (73.33) — 3 enrolled, 2 passed, 1 failed
        CohortReportResponse second = rows.get(1);
        assertThat(second.cohortId()).isEqualTo(highAvgCohort.getId());
        assertThat(second.enrolledCount()).isEqualTo(3L);
        assertThat(second.passedCount()).isEqualTo(2L);
        assertThat(second.averageFinalGrade()).isEqualByComparingTo("73.33");

        // Unclosed cohort with NULL average grade MUST appear LAST (NULLS LAST)
        CohortReportResponse third = rows.get(2);
        assertThat(third.cohortId()).isEqualTo(nullAvgCohort.getId());
        assertThat(third.enrolledCount()).isEqualTo(2L);
        assertThat(third.passedCount()).isZero();
        assertThat(third.averageFinalGrade()).isNull();

        // Cohort with 1 ACTIVE + 2 WITHDRAWN (enrolled=1) and empty cohort (enrolled=0) are excluded
        assertThat(rows).extracting(CohortReportResponse::cohortId)
                .doesNotContain(belowThresholdWithWithdrawnCohort.getId(), zeroEnrollmentCohort.getId());
    }

    @Test
    void minEnrollmentsOfOneIncludesWithdrawnHeavyCohortWithCountOneAndExcludesZeroEnrollmentCohort() {
        List<CohortReportResponse> rows = cohortReportDao.findCohortReports(1);

        assertThat(rows).hasSize(4);
        assertThat(rows).extracting(CohortReportResponse::cohortId)
                .contains(belowThresholdWithWithdrawnCohort.getId())
                .doesNotContain(zeroEnrollmentCohort.getId());

        CohortReportResponse withdrawnCohortRow = rows.stream()
                .filter(r -> r.cohortId().equals(belowThresholdWithWithdrawnCohort.getId()))
                .findFirst()
                .orElseThrow();
        assertThat(withdrawnCohortRow.enrolledCount()).isEqualTo(1L);
        assertThat(withdrawnCohortRow.passedCount()).isZero();
        assertThat(withdrawnCohortRow.averageFinalGrade()).isNull();
    }

    @Test
    void returnsEmptyListWhenNoCohortMeetsThreshold() {
        List<CohortReportResponse> rows = cohortReportDao.findCohortReports(50);

        assertThat(rows).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void usesParameterizedJdbcQueryWithGroupByHavingNullsLastAndQuestionMarkPlaceholder() {
        JdbcTemplate mockJdbcTemplate = mock(JdbcTemplate.class);
        when(mockJdbcTemplate.query(any(String.class), any(RowMapper.class), eq(5))).thenReturn(List.of());

        CohortReportDao dao = new CohortReportDao(mockJdbcTemplate);
        dao.findCohortReports(5);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(mockJdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), eq(5));

        String sql = sqlCaptor.getValue();
        assertThat(sql).containsIgnoringCase("FROM cohort_report_view");
        assertThat(sql).containsIgnoringCase("GROUP BY");
        assertThat(sql).containsIgnoringCase("HAVING");
        assertThat(sql).contains("?");
        assertThat(sql).containsIgnoringCase("NULLS LAST");
        assertThat(sql).doesNotContain("5");
    }

    private User saveStudent(String prefix) {
        return saveUser("Student " + prefix, prefix + "@route.com", Role.STUDENT);
    }

    private User saveUser(String fullName, String email, Role role) {
        User user = new User();
        user.setFullName(fullName);
        user.setEmail(email);
        user.setPassword("hashed-pass");
        user.setRole(role);
        return userRepository.saveAndFlush(user);
    }

    private Course saveCourse(String title, User instructor) {
        Course course = new Course();
        course.setTitle(title);
        course.setDescription("Report test course");
        course.setLevel(CourseLevel.INTERMEDIATE);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(instructor);
        return courseRepository.saveAndFlush(course);
    }

    private Cohort saveCohort(Course course, String name, CohortStatus status) {
        Cohort cohort = new Cohort();
        cohort.setCourse(course);
        cohort.setName(name);
        cohort.setStartDate(LocalDate.of(2027, 1, 1));
        cohort.setEndDate(LocalDate.of(2027, 5, 1));
        cohort.setCapacity(30);
        cohort.setStatus(status);
        return cohortRepository.saveAndFlush(cohort);
    }

    private void saveEnrollment(User student, Cohort cohort, EnrollmentStatus status, BigDecimal finalGrade) {
        Enrollment enrollment = new Enrollment();
        enrollment.setStudent(student);
        enrollment.setCohort(cohort);
        enrollment.setStatus(status);
        enrollment.setFinalGrade(finalGrade);
        enrollmentRepository.saveAndFlush(enrollment);
    }
}
