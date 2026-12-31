package com.route.lms.testcontainers;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import com.route.lms.certificate.entity.Certificate;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.common.response.PagedResponse;
import com.route.lms.course.dto.CourseDetailsResponse;
import com.route.lms.course.dto.CourseSummaryResponse;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.service.CourseCacheService;
import com.route.lms.course.service.CourseService;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.lesson.dto.LessonResponse;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.report.entity.CohortReportView;
import com.route.lms.report.repository.CohortReportRepository;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;
import com.route.lms.tag.entity.Tag;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.annotations.Immutable;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real Oracle 23ai Free Testcontainers integration tests for lms-service.
 * Verifies ddl-auto=validate, Oracle JDBC driver, CLOBs, NUMBER precision/scale,
 * identity sequences, constraints, COHORT_REPORT_VIEW (@Immutable + :minEnrollments + NULL-last),
 * Oracle-safe pagination/tag filtering (no ORA-22848), and transaction rollbacks.
 */
class OraclePersistenceAndReportIT extends AbstractLmsTestcontainersIT {

    @Autowired private DataSource dataSource;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private CourseService courseService;
    @Autowired private CourseCacheService courseCacheService;
    @Autowired private CohortReportRepository cohortReportRepository;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired private EntityManagerFactory emf;

    @BeforeEach
    void setUp() {
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    @Test
    void schemaValidationAndOracleJdbcDriverConfirmed() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();
            assertThat(metaData.getDatabaseProductName()).containsIgnoringCase("Oracle");
            assertThat(metaData.getDriverName()).containsIgnoringCase("Oracle");
        }

        String currentUser = jdbcTemplate.queryForObject("SELECT USER FROM DUAL", String.class);
        assertThat(currentUser).isEqualToIgnoringCase("LMS");

        Integer viewCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM USER_VIEWS WHERE VIEW_NAME = 'COHORT_REPORT_VIEW'",
                Integer.class
        );
        assertThat(viewCount).isEqualTo(1);
    }

    @Test
    void identitySequencesClobsAndNumericPrecisionWorkOnRealOracle() {
        User instructor = saveUser("Oracle Instructor", "oracle-inst@route.com", Role.INSTRUCTOR);
        User student = saveUser("Oracle Student", "oracle-student@route.com", Role.STUDENT);
        assertThat(instructor.getId()).isPositive();
        assertThat(student.getId()).isGreaterThan(instructor.getId());

        String largeDescription = "Oracle CLOB description ".repeat(300); // > 6 KB (exceeds VARCHAR2(4000))
        String largeLessonContent = "Oracle CLOB lesson content ".repeat(300);
        String largeSubmissionContent = "Student CLOB answer ".repeat(300);
        String largeSubmissionFeedback = "Detailed Oracle CLOB feedback ".repeat(250); // 7.5 KB (exceeds VARCHAR2(4000))

        Course course = saveCourse("Oracle Persistence Course", largeDescription, CourseLevel.ADVANCED, CourseStatus.PUBLISHED, instructor, Set.of());
        Lesson lesson = new Lesson();
        lesson.setCourse(course);
        lesson.setTitle("CLOB Lesson");
        lesson.setContent(largeLessonContent);
        lesson.setOrderIndex(1);
        lesson.setDurationMinutes(45);
        lesson = lessonRepository.saveAndFlush(lesson);

        Cohort cohort = saveCohort(course, "Oracle Spring 2027", CohortStatus.IN_PROGRESS);
        Enrollment enrollment = saveEnrollment(student, cohort, EnrollmentStatus.PASSED, new BigDecimal("95.75"));

        Assignment assignment = new Assignment();
        assignment.setCohort(cohort);
        assignment.setTitle("Big Score Assignment");
        assignment.setDescription("Tests Oracle NUMBER(10) max_score and NUMBER(12,2) submission scores");
        assignment.setMaxScore(9_999_999_999L); // full Oracle NUMBER(10) positive ceiling
        assignment.setDueAt(LocalDateTime.of(2027, 5, 1, 23, 59));
        assignment.setLatePolicy(LatePolicy.FIXED_PENALTY);
        assignment.setPenaltyPercent(10);
        assignment = assignmentRepository.saveAndFlush(assignment);

        Submission submission = new Submission();
        submission.setAssignment(assignment);
        submission.setStudent(student);
        submission.setContent(largeSubmissionContent);
        submission.setSubmittedAt(LocalDateTime.of(2027, 5, 2, 10, 0));
        submission.setLate(true);
        submission.setScore(new BigDecimal("9876543210.50"));
        submission.setFinalScore(new BigDecimal("8888888889.45"));
        submission.setFeedback(largeSubmissionFeedback);
        submission.setStatus(SubmissionStatus.GRADED);
        submission = submissionRepository.saveAndFlush(submission);

        Certificate certificate = Certificate.builder()
                .enrollment(enrollment)
                .verificationCode("ORCL23AI")
                .finalGrade(new BigDecimal("95.75"))
                .issuedAt(LocalDateTime.now())
                .build();
        certificate = certificateRepository.saveAndFlush(certificate);

        Course reloadedCourse = courseRepository.findById(course.getId()).orElseThrow();
        assertThat(reloadedCourse.getDescription()).isEqualTo(largeDescription);

        Lesson reloadedLesson = lessonRepository.findById(lesson.getId()).orElseThrow();
        assertThat(reloadedLesson.getContent()).isEqualTo(largeLessonContent);

        Assignment reloadedAssignment = assignmentRepository.findById(assignment.getId()).orElseThrow();
        assertThat(reloadedAssignment.getMaxScore()).isEqualTo(9_999_999_999L);

        Submission reloadedSubmission = submissionRepository.findById(submission.getId()).orElseThrow();
        assertThat(reloadedSubmission.getContent()).isEqualTo(largeSubmissionContent);
        assertThat(reloadedSubmission.getFeedback()).isEqualTo(largeSubmissionFeedback);
        assertThat(reloadedSubmission.getLate()).isTrue();
        assertThat(reloadedSubmission.getScore()).isEqualByComparingTo("9876543210.50");
        assertThat(reloadedSubmission.getFinalScore()).isEqualByComparingTo("8888888889.45");

        Boolean rawIsLate = jdbcTemplate.queryForObject(
                "SELECT is_late FROM submissions WHERE id = ?",
                Boolean.class,
                submission.getId()
        );
        assertThat(rawIsLate).isTrue();

        Certificate reloadedCert = certificateRepository.findById(certificate.getId()).orElseThrow();
        assertThat(reloadedCert.getVerificationCode()).isEqualTo("ORCL23AI");
        assertThat(reloadedCert.getFinalGrade()).isEqualByComparingTo("95.75");
    }

    @Test
    void oracleUniqueCheckAndForeignKeyConstraintsAreEnforced() {
        User instructor = saveUser("Constraint Instructor", "dup-email@route.com", Role.INSTRUCTOR);
        User student = saveUser("Constraint Student", "constraint-student@route.com", Role.STUDENT);

        // 1. UNIQUE constraint: uq_users_email
        User duplicateEmailUser = new User();
        duplicateEmailUser.setFullName("Duplicate Email");
        duplicateEmailUser.setEmail("dup-email@route.com");
        duplicateEmailUser.setPassword("hashed");
        duplicateEmailUser.setRole(Role.STUDENT);
        assertThatThrownBy(() -> userRepository.saveAndFlush(duplicateEmailUser))
                .isInstanceOf(DataIntegrityViolationException.class);

        Course course = saveCourse("Constraint Course", "Desc", CourseLevel.BEGINNER, CourseStatus.PUBLISHED, instructor, Set.of());
        Cohort cohort = saveCohort(course, "Constraint Cohort", CohortStatus.OPEN);
        saveEnrollment(student, cohort, EnrollmentStatus.ACTIVE, null);

        // 2. UNIQUE constraint: uq_enrollments_student_cohort
        Enrollment duplicateEnrollment = new Enrollment();
        duplicateEnrollment.setStudent(student);
        duplicateEnrollment.setCohort(cohort);
        duplicateEnrollment.setStatus(EnrollmentStatus.ACTIVE);
        assertThatThrownBy(() -> enrollmentRepository.saveAndFlush(duplicateEnrollment))
                .isInstanceOf(DataIntegrityViolationException.class);

        // 3. CHECK constraint: chk_cohorts_capacity (1..200)
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO cohorts (course_id, name, start_date, end_date, capacity, status) VALUES (?, ?, DATE '2027-01-01', DATE '2027-06-01', 201, 'OPEN')",
                course.getId(), "Over Capacity"
        )).isInstanceOf(DataIntegrityViolationException.class);

        // 4. FOREIGN KEY constraint: fk_courses_instructor
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO courses (title, description, course_level, status, instructor_id) VALUES ('Bad FK', 'Desc', 'BEGINNER', 'DRAFT', 9999999)"
        )).isInstanceOf(DataIntegrityViolationException.class);

        // 5. CHECK constraint: chk_enrollments_final_grade (0..100)
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE enrollments SET final_grade = 105.00 WHERE student_id = ? AND cohort_id = ?",
                student.getId(), cohort.getId()
        )).isInstanceOf(DataIntegrityViolationException.class);

        // 6. CHECK constraint: chk_submissions_score (>= 0)
        Assignment assignment = new Assignment();
        assignment.setCohort(cohort);
        assignment.setTitle("Negative Score Guard");
        assignment.setDescription("Desc");
        assignment.setMaxScore(100L);
        assignment.setDueAt(LocalDateTime.of(2027, 5, 1, 23, 59));
        assignment.setLatePolicy(LatePolicy.REJECT_LATE);
        assignment = assignmentRepository.saveAndFlush(assignment);
        Long assignmentId = assignment.getId();
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO submissions (assignment_id, student_id, content, is_late, score, status) VALUES (?, ?, 'Ans', FALSE, -1.00, 'GRADED')",
                assignmentId, student.getId()
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void courseDetailsWithThreeTagsAndThreeLessonsLoadsInExactlyOneSqlQueryOnOracle() {
        User instructor = saveUser("Single Query Inst", "single-q-inst@route.com", Role.INSTRUCTOR);
        Tag t1 = tagRepository.saveAndFlush(new Tag("java"));
        Tag t2 = tagRepository.saveAndFlush(new Tag("spring"));
        Tag t3 = tagRepository.saveAndFlush(new Tag("oracle"));

        Course course = saveCourse(
                "Single Query Oracle Course",
                "Long Oracle CLOB description ".repeat(150),
                CourseLevel.ADVANCED,
                CourseStatus.PUBLISHED,
                instructor,
                Set.of(t1, t2, t3)
        );
        for (int i = 3; i >= 1; i--) { // inserted in reverse order intentionally
            Lesson lesson = new Lesson();
            lesson.setCourse(course);
            lesson.setTitle("Lesson " + i);
            lesson.setContent("Oracle CLOB lesson content " + i);
            lesson.setOrderIndex(i);
            lesson.setDurationMinutes(20 * i);
            lessonRepository.saveAndFlush(lesson);
        }

        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        courseCacheService.evictCourseDetails(course.getId());
        stats.clear();

        CourseDetailsResponse details = courseCacheService.getCourseDetails(course.getId());
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
        assertThat(details.tags()).containsExactly("java", "oracle", "spring");
        assertThat(details.lessons()).hasSize(3);
        assertThat(details.lessons()).extracting(LessonResponse::orderIndex).containsExactly(1, 2, 3);

        // Second call served from Redis with 0 SQL statements
        stats.clear();
        CourseDetailsResponse cached = courseCacheService.getCourseDetails(course.getId());
        assertThat(stats.getPrepareStatementCount()).isZero();
        assertThat(cached).isEqualTo(details);
    }

    @Test
    void courseListingWithClobAndTagFilterExecutesWithoutOra22848() {
        User instructor = saveUser("Catalog Instructor", "catalog-inst@route.com", Role.INSTRUCTOR);
        Tag javaTag = tagRepository.saveAndFlush(new Tag("java"));
        Tag oracleTag = tagRepository.saveAndFlush(new Tag("oracle"));

        saveCourse("Alpha Java Backend", "CLOB description A ".repeat(100), CourseLevel.INTERMEDIATE, CourseStatus.PUBLISHED, instructor, Set.of(javaTag, oracleTag));
        saveCourse("Beta Java Spring", "CLOB description B ".repeat(100), CourseLevel.INTERMEDIATE, CourseStatus.PUBLISHED, instructor, Set.of(javaTag));
        saveCourse("Gamma Draft Course", "CLOB description C", CourseLevel.INTERMEDIATE, CourseStatus.DRAFT, instructor, Set.of(javaTag));

        PagedResponse<CourseSummaryResponse> page = courseService.listPublishedCourses(
                "java",
                CourseLevel.INTERMEDIATE,
                "java",
                0,
                1,
                "title"
        );

        assertThat(page.totalItems()).isEqualTo(2);
        assertThat(page.totalPages()).isEqualTo(2);
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).title()).isEqualTo("Alpha Java Backend");

        PagedResponse<CourseSummaryResponse> oracleTagged = courseService.listPublishedCourses(
                null, null, "oracle", 0, 10, "createdAt"
        );
        assertThat(oracleTagged.items()).extracting(CourseSummaryResponse::title)
                .containsExactly("Alpha Java Backend");
    }

    @Test
    void cohortReportViewHonorsMinEnrollmentsNullLastOrderingAndImmutable() {
        assertThat(CohortReportView.class.isAnnotationPresent(Immutable.class)).isTrue();

        User instructor = saveUser("Report Instructor", "report-inst@route.com", Role.INSTRUCTOR);
        Course course = saveCourse("Report Course", "Report desc", CourseLevel.ADVANCED, CourseStatus.PUBLISHED, instructor, Set.of());

        Cohort highGraded = saveCohort(course, "High Graded Cohort", CohortStatus.COMPLETED);
        saveEnrollment(saveUser("S1", "s1-rep@route.com", Role.STUDENT), highGraded, EnrollmentStatus.PASSED, new BigDecimal("92.00"));
        saveEnrollment(saveUser("S2", "s2-rep@route.com", Role.STUDENT), highGraded, EnrollmentStatus.PASSED, new BigDecimal("84.00"));
        saveEnrollment(saveUser("SW", "sw-rep@route.com", Role.STUDENT), highGraded, EnrollmentStatus.WITHDRAWN, null);

        Cohort unclosed = saveCohort(course, "Unclosed Active Cohort", CohortStatus.IN_PROGRESS);
        saveEnrollment(saveUser("S3", "s3-rep@route.com", Role.STUDENT), unclosed, EnrollmentStatus.ACTIVE, null);
        saveEnrollment(saveUser("S4", "s4-rep@route.com", Role.STUDENT), unclosed, EnrollmentStatus.ACTIVE, null);

        Cohort tooSmall = saveCohort(course, "Small Cohort", CohortStatus.OPEN);
        saveEnrollment(saveUser("S5", "s5-rep@route.com", Role.STUDENT), tooSmall, EnrollmentStatus.ACTIVE, null);

        List<CohortReportView> rows = cohortReportRepository.findByMinEnrollments(2L);

        assertThat(rows).hasSize(2);
        // Graded cohort first, WITHDRAWN excluded from enrolled_count
        assertThat(rows.get(0).getCohortId()).isEqualTo(highGraded.getId());
        assertThat(rows.get(0).getEnrolledCount()).isEqualTo(2L);
        assertThat(rows.get(0).getPassedCount()).isEqualTo(2L);
        assertThat(rows.get(0).getAverageFinalGrade()).isEqualByComparingTo("88.00");

        // NULL average_final_grade ordered LAST on real Oracle
        assertThat(rows.get(1).getCohortId()).isEqualTo(unclosed.getId());
        assertThat(rows.get(1).getEnrolledCount()).isEqualTo(2L);
        assertThat(rows.get(1).getPassedCount()).isEqualTo(0L);
        assertThat(rows.get(1).getAverageFinalGrade()).isNull();
    }

    @Test
    void transactionRollbackRevertsOracleChangesCleanly() {
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            saveUser("Rolled Back User", "rollback-oracle@route.com", Role.STUDENT);
            throw new IllegalStateException("Forced rollback on Oracle");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(userRepository.findByEmail("rollback-oracle@route.com")).isEmpty();
    }

    private User saveUser(String fullName, String email, Role role) {
        User u = new User();
        u.setFullName(fullName);
        u.setEmail(email);
        u.setPassword("$2a$10$abcdefghijklmnopqrstuuMZ9w3yJ8f7O0lWqR0XyZ1abcdEfGhi");
        u.setRole(role);
        return userRepository.saveAndFlush(u);
    }

    private Course saveCourse(String title, String description, CourseLevel level, CourseStatus status, User instructor, Set<Tag> tags) {
        Course c = new Course();
        c.setTitle(title);
        c.setDescription(description);
        c.setLevel(level);
        c.setStatus(status);
        c.setInstructor(instructor);
        c.setTags(new HashSet<>(tags));
        return courseRepository.saveAndFlush(c);
    }

    private Cohort saveCohort(Course course, String name, CohortStatus status) {
        Cohort ch = new Cohort();
        ch.setCourse(course);
        ch.setName(name);
        ch.setStartDate(LocalDate.of(2027, 1, 1));
        ch.setEndDate(LocalDate.of(2027, 6, 1));
        ch.setCapacity(30);
        ch.setStatus(status);
        return cohortRepository.saveAndFlush(ch);
    }

    private Enrollment saveEnrollment(User student, Cohort cohort, EnrollmentStatus status, BigDecimal finalGrade) {
        Enrollment e = new Enrollment();
        e.setStudent(student);
        e.setCohort(cohort);
        e.setStatus(status);
        e.setFinalGrade(finalGrade);
        return enrollmentRepository.saveAndFlush(e);
    }
}
