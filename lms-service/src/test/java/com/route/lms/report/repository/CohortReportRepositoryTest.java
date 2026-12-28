package com.route.lms.report.repository;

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
import com.route.lms.report.entity.CohortReportView;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/sql/cohort-report-view-h2.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class CohortReportRepositoryTest {

    @Autowired private CohortReportRepository cohortReportRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;

    private Cohort highAvgCohort;
    private Cohort tieAvgCohort;
    private Cohort midAvgCohort;
    private Cohort nullAvgCohort;
    private Cohort withdrawnHeavyCohort;
    private Cohort zeroEnrollmentCohort;

    @BeforeEach
    void setUp() {
        long suffix = System.nanoTime();
        User instructor = saveUser("Report Instructor", "jpa-rep-inst-" + suffix + "@route.com", Role.INSTRUCTOR);

        Course springCourse = saveCourse("Spring Boot Mastery " + suffix, instructor);
        Course javaCourse = saveCourse("Java Core " + suffix, instructor);

        // Cohort 1: 2 PASSED (95, 85) -> enrolled=2, passed=2, avg=90.00
        highAvgCohort = saveCohort(javaCourse, "High Avg Cohort A", CohortStatus.COMPLETED);
        saveEnrollment(saveStudent("s1-" + suffix), highAvgCohort, EnrollmentStatus.PASSED, new BigDecimal("95.00"));
        saveEnrollment(saveStudent("s2-" + suffix), highAvgCohort, EnrollmentStatus.PASSED, new BigDecimal("85.00"));

        // Cohort 2: 2 PASSED (90, 90) -> enrolled=2, passed=2, avg=90.00 (tie with Cohort 1 -> deterministic cohortId ASC)
        tieAvgCohort = saveCohort(springCourse, "High Avg Cohort B", CohortStatus.COMPLETED);
        saveEnrollment(saveStudent("s3-" + suffix), tieAvgCohort, EnrollmentStatus.PASSED, new BigDecimal("90.00"));
        saveEnrollment(saveStudent("s4-" + suffix), tieAvgCohort, EnrollmentStatus.PASSED, new BigDecimal("90.00"));

        // Cohort 3: 3 enrollments (2 PASSED 90 & 80, 1 FAILED 50) -> enrolled=3, passed=2, avg=73.33
        midAvgCohort = saveCohort(springCourse, "Mid Avg Cohort", CohortStatus.COMPLETED);
        saveEnrollment(saveStudent("s5-" + suffix), midAvgCohort, EnrollmentStatus.PASSED, new BigDecimal("90.00"));
        saveEnrollment(saveStudent("s6-" + suffix), midAvgCohort, EnrollmentStatus.PASSED, new BigDecimal("80.00"));
        saveEnrollment(saveStudent("s7-" + suffix), midAvgCohort, EnrollmentStatus.FAILED, new BigDecimal("50.00"));

        // Cohort 4: 2 ACTIVE (unclosed -> NULL average grade)
        nullAvgCohort = saveCohort(springCourse, "Unclosed Null Avg Cohort", CohortStatus.IN_PROGRESS);
        saveEnrollment(saveStudent("s8-" + suffix), nullAvgCohort, EnrollmentStatus.ACTIVE, null);
        saveEnrollment(saveStudent("s9-" + suffix), nullAvgCohort, EnrollmentStatus.ACTIVE, null);

        // Cohort 5: 1 ACTIVE + 2 WITHDRAWN -> enrolled=1 (WITHDRAWN excluded)
        withdrawnHeavyCohort = saveCohort(javaCourse, "Withdrawn Heavy Cohort", CohortStatus.IN_PROGRESS);
        saveEnrollment(saveStudent("s10-" + suffix), withdrawnHeavyCohort, EnrollmentStatus.ACTIVE, null);
        saveEnrollment(saveStudent("s11-" + suffix), withdrawnHeavyCohort, EnrollmentStatus.WITHDRAWN, null);
        saveEnrollment(saveStudent("s12-" + suffix), withdrawnHeavyCohort, EnrollmentStatus.WITHDRAWN, null);

        // Cohort 6: 0 enrollments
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
    void entityIsAnnotatedWithImmutableEntityTableAndCohortIdAsId() throws Exception {
        assertThat(CohortReportView.class.isAnnotationPresent(Entity.class)).isTrue();
        assertThat(CohortReportView.class.isAnnotationPresent(Immutable.class)).isTrue();
        Table table = CohortReportView.class.getAnnotation(Table.class);
        assertThat(table).isNotNull();
        assertThat(table.name()).isEqualTo("cohort_report_view");
        assertThat(CohortReportView.class.getDeclaredField("cohortId").isAnnotationPresent(Id.class)).isTrue();

        Method method = CohortReportRepository.class.getMethod("findByMinEnrollments", long.class);
        Query query = method.getAnnotation(Query.class);
        assertThat(query).isNotNull();
        assertThat(query.value()).contains(":minEnrollments");
        assertThat(query.value()).containsIgnoringCase("r.averageFinalGrade IS NULL");
        assertThat(query.value()).containsIgnoringCase("r.averageFinalGrade DESC");
        Param param = method.getParameters()[0].getAnnotation(Param.class);
        assertThat(param).isNotNull();
        assertThat(param.value()).isEqualTo("minEnrollments");
    }

    @Test
    void filtersByMinEnrollmentsSortsByAverageDescNullsLastWithDeterministicTieBreakerAndExcludesWithdrawn() {
        List<CohortReportView> rows = cohortReportRepository.findByMinEnrollments(2L);

        assertThat(rows).hasSize(4);

        // Tie on 90.00 -> deterministic secondary ordering by cohortId ASC
        assertThat(rows.get(0).getCohortId()).isEqualTo(highAvgCohort.getId());
        assertThat(rows.get(0).getCourseTitle()).isEqualTo(highAvgCohort.getCourse().getTitle());
        assertThat(rows.get(0).getCohortName()).isEqualTo("High Avg Cohort A");
        assertThat(rows.get(0).getEnrolledCount()).isEqualTo(2L);
        assertThat(rows.get(0).getPassedCount()).isEqualTo(2L);
        assertThat(rows.get(0).getAverageFinalGrade()).isEqualByComparingTo("90.00");

        assertThat(rows.get(1).getCohortId()).isEqualTo(tieAvgCohort.getId());
        assertThat(rows.get(1).getAverageFinalGrade()).isEqualByComparingTo("90.00");

        assertThat(rows.get(2).getCohortId()).isEqualTo(midAvgCohort.getId());
        assertThat(rows.get(2).getEnrolledCount()).isEqualTo(3L);
        assertThat(rows.get(2).getPassedCount()).isEqualTo(2L);
        assertThat(rows.get(2).getAverageFinalGrade()).isEqualByComparingTo("73.33");

        // Unclosed cohort with NULL average grade MUST appear LAST
        assertThat(rows.get(3).getCohortId()).isEqualTo(nullAvgCohort.getId());
        assertThat(rows.get(3).getEnrolledCount()).isEqualTo(2L);
        assertThat(rows.get(3).getPassedCount()).isZero();
        assertThat(rows.get(3).getAverageFinalGrade()).isNull();

        // Withdrawn-heavy (enrolled=1) and empty cohort (enrolled=0) excluded
        assertThat(rows).extracting(CohortReportView::getCohortId)
                .doesNotContain(withdrawnHeavyCohort.getId(), zeroEnrollmentCohort.getId());
    }

    @Test
    void returnsEmptyListWhenNoCohortMeetsThreshold() {
        assertThat(cohortReportRepository.findByMinEnrollments(50L)).isEmpty();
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
        course.setDescription("JPA report test course");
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
