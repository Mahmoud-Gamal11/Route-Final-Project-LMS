package com.route.lms.report;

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
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql(scripts = "/sql/cohort-report-view-h2.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class CohortReportIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;

    private Cohort topCohort;
    private Cohort unclosedCohort;

    @BeforeEach
    void setUp() {
        long suffix = System.nanoTime();
        User instructor = saveUser("Int Instructor", "int-rep-inst-" + suffix + "@route.com", Role.INSTRUCTOR);
        Course course = new Course();
        course.setTitle("Integration Report Course " + suffix);
        course.setDescription("End-to-end JDBC report test");
        course.setLevel(CourseLevel.ADVANCED);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(instructor);
        course = courseRepository.saveAndFlush(course);

        topCohort = saveCohort(course, "Top Graded Cohort", CohortStatus.COMPLETED);
        saveEnrollment(saveUser("S1", "s1-int-" + suffix + "@route.com", Role.STUDENT), topCohort, EnrollmentStatus.PASSED, new BigDecimal("92.00"));
        saveEnrollment(saveUser("S2", "s2-int-" + suffix + "@route.com", Role.STUDENT), topCohort, EnrollmentStatus.PASSED, new BigDecimal("84.00"));

        unclosedCohort = saveCohort(course, "Unclosed Active Cohort", CohortStatus.IN_PROGRESS);
        saveEnrollment(saveUser("S3", "s3-int-" + suffix + "@route.com", Role.STUDENT), unclosedCohort, EnrollmentStatus.ACTIVE, null);
        saveEnrollment(saveUser("S4", "s4-int-" + suffix + "@route.com", Role.STUDENT), unclosedCohort, EnrollmentStatus.ACTIVE, null);
    }

    @AfterEach
    void tearDown() {
        enrollmentRepository.deleteAll();
        cohortRepository.deleteAll();
        courseRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void endToEndAdminRequestQueriesRealH2ViewAndReturnsSortedReports() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reports/cohorts").param("minEnrollments", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].cohortId").value(topCohort.getId()))
                .andExpect(jsonPath("$.data[0].enrolledCount").value(2))
                .andExpect(jsonPath("$.data[0].passedCount").value(2))
                .andExpect(jsonPath("$.data[0].averageFinalGrade").value(88.0))
                .andExpect(jsonPath("$.data[1].cohortId").value(unclosedCohort.getId()))
                .andExpect(jsonPath("$.data[1].enrolledCount").value(2))
                .andExpect(jsonPath("$.data[1].passedCount").value(0));
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void endToEndStudentRequestIsForbidden() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reports/cohorts").param("minEnrollments", "1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private User saveUser(String fullName, String email, Role role) {
        User u = new User();
        u.setFullName(fullName);
        u.setEmail(email);
        u.setPassword("hashed-pass");
        u.setRole(role);
        return userRepository.saveAndFlush(u);
    }

    private Cohort saveCohort(Course course, String name, CohortStatus status) {
        Cohort c = new Cohort();
        c.setCourse(course);
        c.setName(name);
        c.setStartDate(LocalDate.of(2027, 1, 1));
        c.setEndDate(LocalDate.of(2027, 6, 1));
        c.setCapacity(30);
        c.setStatus(status);
        return cohortRepository.saveAndFlush(c);
    }

    private void saveEnrollment(User student, Cohort cohort, EnrollmentStatus status, BigDecimal grade) {
        Enrollment e = new Enrollment();
        e.setStudent(student);
        e.setCohort(cohort);
        e.setStatus(status);
        e.setFinalGrade(grade);
        enrollmentRepository.saveAndFlush(e);
    }
}
