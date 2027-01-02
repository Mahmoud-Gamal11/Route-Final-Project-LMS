package com.route.lms.enrollment.service;

import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.BusinessRuleException;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.response.PagedResponse;
import com.route.lms.course.entity.Course;
import com.route.lms.enrollment.dto.CohortRosterItemResponse;
import com.route.lms.enrollment.dto.EnrollmentResponse;
import com.route.lms.enrollment.dto.MyEnrollmentResponse;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.event.EnrollmentConfirmed;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.progress.repository.LessonProgressRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnrollmentServiceTest {

    @Mock private EnrollmentRepository enrollmentRepository;
    @Mock private CohortRepository cohortRepository;
    @Mock private UserRepository userRepository;
    @Mock private LessonProgressRepository lessonProgressRepository;
    @Mock private LessonRepository lessonRepository;
    @Mock private EntityManager entityManager;
    @Mock private ApplicationEventPublisher eventPublisher;

    private EnrollmentTransactionService transactionService;
    private EnrollmentService service;
    private User student;
    private User otherStudent;
    private User instructor;
    private User otherInstructor;
    private User admin;
    private Course prerequisite;
    private Course course;
    private Cohort cohort;

    @BeforeEach
    void setUp() {
        transactionService = new EnrollmentTransactionService(
                enrollmentRepository,
                cohortRepository,
                userRepository,
                entityManager,
                eventPublisher
        );
        service = new EnrollmentService(
                transactionService,
                enrollmentRepository,
                cohortRepository,
                userRepository,
                lessonProgressRepository,
                lessonRepository
        );
        student = user(1L, "student@route.com", "Ahmed", Role.STUDENT);
        otherStudent = user(2L, "other@route.com", "Omar", Role.STUDENT);
        instructor = user(3L, "inst@route.com", "Dr. Sara", Role.INSTRUCTOR);
        otherInstructor = user(4L, "inst2@route.com", "Dr. Ali", Role.INSTRUCTOR);
        admin = user(5L, "admin@route.com", "Admin", Role.ADMIN);

        prerequisite = new Course();
        prerequisite.setId(100L);
        prerequisite.setTitle("Java Core");

        course = new Course();
        course.setId(101L);
        course.setTitle("Spring Boot");
        course.setInstructor(instructor);

        cohort = new Cohort();
        cohort.setId(200L);
        cohort.setName("Spring Boot - Feb 2027");
        cohort.setCourse(course);
        cohort.setCapacity(2);
        cohort.setStatus(CohortStatus.OPEN);
    }

    @Test
    void enrollFailsWhenCohortNotOpen() {
        cohort.setStatus(CohortStatus.IN_PROGRESS);
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));

        assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COHORT_NOT_OPEN");
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void enrollFailsWhenStudentAlreadyEnrolled() {
        Enrollment existing = enrollment(50L, student, cohort, EnrollmentStatus.ACTIVE);
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdAndCohortId(1L, 200L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("ALREADY_ENROLLED");
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void enrollFailsWhenPrerequisiteNotPassed() {
        course.setPrerequisite(prerequisite);
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdAndCohortId(1L, 200L)).thenReturn(Optional.empty());
        when(enrollmentRepository.existsByStudentIdAndCohortCourseIdAndStatus(1L, 100L, EnrollmentStatus.PASSED))
                .thenReturn(false);

        assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("PREREQUISITE_NOT_MET");
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void enrollFailsWhenCohortIsFull() {
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdAndCohortId(1L, 200L)).thenReturn(Optional.empty());
        when(enrollmentRepository.countByCohortIdAndStatus(200L, EnrollmentStatus.ACTIVE)).thenReturn(2L);

        assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COHORT_FULL");
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void enrollSuccessPublishesEnrollmentConfirmedEvent() {
        course.setPrerequisite(prerequisite);
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdAndCohortId(1L, 200L)).thenReturn(Optional.empty());
        when(enrollmentRepository.existsByStudentIdAndCohortCourseIdAndStatus(1L, 100L, EnrollmentStatus.PASSED))
                .thenReturn(true);
        when(enrollmentRepository.countByCohortIdAndStatus(200L, EnrollmentStatus.ACTIVE)).thenReturn(1L);
        when(enrollmentRepository.saveAndFlush(any(Enrollment.class))).thenAnswer(inv -> {
            Enrollment e = inv.getArgument(0);
            e.setId(77L);
            return e;
        });

        EnrollmentResponse res = service.enroll(200L, "student@route.com");

        assertThat(res.id()).isEqualTo(77L);
        assertThat(res.status()).isEqualTo(EnrollmentStatus.ACTIVE);
        ArgumentCaptor<EnrollmentConfirmed> eventCaptor = ArgumentCaptor.forClass(EnrollmentConfirmed.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().enrollmentId()).isEqualTo(77L);
        assertThat(eventCaptor.getValue().studentEmail()).isEqualTo("student@route.com");
    }

    @Test
    void withdrawnEnrollmentAllowsReEnrollmentAndFreesCapacity() {
        Enrollment withdrawn = enrollment(50L, student, cohort, EnrollmentStatus.WITHDRAWN);
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdAndCohortId(1L, 200L)).thenReturn(Optional.of(withdrawn));
        when(enrollmentRepository.countByCohortIdAndStatus(200L, EnrollmentStatus.ACTIVE)).thenReturn(1L);
        when(enrollmentRepository.saveAndFlush(withdrawn)).thenReturn(withdrawn);

        EnrollmentResponse res = service.enroll(200L, "student@route.com");

        assertThat(res.status()).isEqualTo(EnrollmentStatus.ACTIVE);
        verify(eventPublisher).publishEvent(any(EnrollmentConfirmed.class));
    }

    @Test
    void duplicateKeyConstraintTranslatesToAlreadyEnrolled409() {
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdAndCohortId(1L, 200L)).thenReturn(Optional.empty());
        when(enrollmentRepository.countByCohortIdAndStatus(200L, EnrollmentStatus.ACTIVE)).thenReturn(0L);
        ConstraintViolationException cve = new ConstraintViolationException(
                "unique constraint violated",
                new java.sql.SQLException("ORA-00001: unique constraint (LMS.UQ_ENROLLMENTS_STUDENT_COHORT) violated", "23000", 1),
                "LMS.UQ_ENROLLMENTS_STUDENT_COHORT"
        );
        DataIntegrityViolationException dive = new DataIntegrityViolationException("duplicate enrollment", cve);
        when(enrollmentRepository.saveAndFlush(any(Enrollment.class))).thenThrow(dive);

        assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .hasCause(dive)
                .extracting("code").isEqualTo("ALREADY_ENROLLED");
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void unrelatedDataIntegrityViolationIsRethrownAndNotMisreportedAsAlreadyEnrolled() {
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdAndCohortId(1L, 200L)).thenReturn(Optional.empty());
        when(enrollmentRepository.countByCohortIdAndStatus(200L, EnrollmentStatus.ACTIVE)).thenReturn(0L);
        ConstraintViolationException fkCve = new ConstraintViolationException(
                "foreign key violation",
                new java.sql.SQLException("ORA-02291: integrity constraint (LMS.FK_ENROLLMENTS_COHORT) violated", "23000", 2291),
                "LMS.FK_ENROLLMENTS_COHORT"
        );
        DataIntegrityViolationException dive = new DataIntegrityViolationException("fk violation", fkCve);
        when(enrollmentRepository.saveAndFlush(any(Enrollment.class))).thenThrow(dive);

        assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                .isSameAs(dive);
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void exactConstraintNormalizationAcceptsLegitimateVariationsAndRejectsFalsePositives() {
        // A. Exact matching — legitimate variations
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("UQ_ENROLLMENTS_STUDENT_COHORT")).isTrue();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("uq_enrollments_student_cohort")).isTrue();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("Uq_Enrollments_Student_Cohort")).isTrue();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("LMS.UQ_ENROLLMENTS_STUDENT_COHORT")).isTrue();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("\"LMS\".\"UQ_ENROLLMENTS_STUDENT_COHORT\"")).isTrue();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("\"UQ_ENROLLMENTS_STUDENT_COHORT\"")).isTrue();

        // B. False-positive protection
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("UQ_ENROLLMENTS_STUDENT_COHORT_V2")).isFalse();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("PREFIX_UQ_ENROLLMENTS_STUDENT_COHORT")).isFalse();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("LMS.UQ_ENROLLMENTS_STUDENT_COHORT_EXTRA")).isFalse();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("LMS.UQ_USERS_EMAIL")).isFalse();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("LMS.FK_ENROLLMENTS_COHORT")).isFalse();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("LMS.CHK_ENROLLMENTS_STATUS")).isFalse();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("A.B.UQ_ENROLLMENTS_STUDENT_COHORT")).isFalse();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("\"UQ_ENROLLMENTS_STUDENT_COHORT")).isFalse();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint("")).isFalse();
        assertThat(EnrollmentTransactionService.matchesDuplicateEnrollmentConstraint(null)).isFalse();
    }

    @Test
    void longerConstraintContainingTargetNameIsNotTranslatedToAlreadyEnrolled() {
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdAndCohortId(1L, 200L)).thenReturn(Optional.empty());
        when(enrollmentRepository.countByCohortIdAndStatus(200L, EnrollmentStatus.ACTIVE)).thenReturn(0L);
        ConstraintViolationException longerCve = new ConstraintViolationException(
                "unique constraint violated",
                new java.sql.SQLException("ORA-00001: unique constraint (LMS.UQ_ENROLLMENTS_STUDENT_COHORT_EXTRA) violated", "23000", 1),
                "LMS.UQ_ENROLLMENTS_STUDENT_COHORT_EXTRA"
        );
        DataIntegrityViolationException dive = new DataIntegrityViolationException("other unique", longerCve);
        when(enrollmentRepository.saveAndFlush(any(Enrollment.class))).thenThrow(dive);

        assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                .isSameAs(dive);
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void checkNotNullAndUnparseableJdbcViolationsAreRethrownUntouched() {
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdAndCohortId(1L, 200L)).thenReturn(Optional.empty());
        when(enrollmentRepository.countByCohortIdAndStatus(200L, EnrollmentStatus.ACTIVE)).thenReturn(0L);

        // CHECK constraint
        DataIntegrityViolationException checkErr = new DataIntegrityViolationException(
                "check",
                new ConstraintViolationException("chk", new java.sql.SQLException("ORA-02290", "23000", 2290), "LMS.CHK_ENROLLMENTS_STATUS")
        );
        // NOT NULL violation
        DataIntegrityViolationException notNullErr = new DataIntegrityViolationException(
                "not null",
                new java.sql.SQLException("ORA-01400: cannot insert NULL into (LMS.ENROLLMENTS.STATUS)", "23000", 1400)
        );
        // JDBC unique violation with unknown constraint name
        DataIntegrityViolationException unknownUnique = new DataIntegrityViolationException(
                "unique unknown",
                new java.sql.SQLException("ORA-00001: unique constraint (LMS.SYS_C009999) violated", "23000", 1)
        );
        // Unparseable JDBC message mentioning text without structured constraint syntax
        DataIntegrityViolationException unparseableMsg = new DataIntegrityViolationException(
                "unparseable",
                new java.sql.SQLException("duplicate key uq_enrollments_student_cohort in arbitrary text", "23505", 1)
        );

        for (DataIntegrityViolationException ex : List.of(checkErr, notNullErr, unknownUnique, unparseableMsg)) {
            when(enrollmentRepository.saveAndFlush(any(Enrollment.class))).thenThrow(ex);
            assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                    .isSameAs(ex);
        }
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void jdbcOracleOra00001ForExactConstraintTranslatesToAlreadyEnrolledWithCause() {
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdAndCohortId(1L, 200L)).thenReturn(Optional.empty());
        when(enrollmentRepository.countByCohortIdAndStatus(200L, EnrollmentStatus.ACTIVE)).thenReturn(0L);

        DataIntegrityViolationException dive = new DataIntegrityViolationException(
                "ora-00001",
                new java.sql.SQLException(
                        "ORA-00001: unique constraint (\"LMS\".\"UQ_ENROLLMENTS_STUDENT_COHORT\") violated",
                        "23000",
                        1
                )
        );
        when(enrollmentRepository.saveAndFlush(any(Enrollment.class))).thenThrow(dive);

        assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .hasCause(dive)
                .extracting("code").isEqualTo("ALREADY_ENROLLED");
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void withdrawByOwnerSetsStatusToWithdrawnWithoutDeleting() {
        Enrollment e = enrollment(50L, student, cohort, EnrollmentStatus.ACTIVE);
        when(enrollmentRepository.findByIdWithStudentAndCohort(50L)).thenReturn(Optional.of(e));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.save(e)).thenReturn(e);

        EnrollmentResponse res = service.withdraw(50L, "student@route.com");

        assertThat(res.status()).isEqualTo(EnrollmentStatus.WITHDRAWN);
        verify(enrollmentRepository, never()).delete(any());
    }

    @Test
    void withdrawByAnotherStudentThrowsAccessDenied() {
        Enrollment e = enrollment(50L, student, cohort, EnrollmentStatus.ACTIVE);
        when(enrollmentRepository.findByIdWithStudentAndCohort(50L)).thenReturn(Optional.of(e));
        when(userRepository.findByEmail("other@route.com")).thenReturn(Optional.of(otherStudent));

        assertThatThrownBy(() -> service.withdraw(50L, "other@route.com"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void withdrawFromCompletedCohortThrows409() {
        cohort.setStatus(CohortStatus.COMPLETED);
        Enrollment e = enrollment(50L, student, cohort, EnrollmentStatus.ACTIVE);
        when(enrollmentRepository.findByIdWithStudentAndCohort(50L)).thenReturn(Optional.of(e));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));

        assertThatThrownBy(() -> service.withdraw(50L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COHORT_ALREADY_COMPLETED");
    }

    @Test
    void myEnrollmentsReturnsRealProgressPercentagesPerEnrollment() {
        Course course2 = new Course();
        course2.setId(102L);
        course2.setTitle("Oracle SQL");
        Cohort cohort2 = new Cohort();
        cohort2.setId(201L);
        cohort2.setName("SQL - Mar 2027");
        cohort2.setCourse(course2);

        Enrollment e1 = enrollment(50L, student, cohort, EnrollmentStatus.ACTIVE);
        Enrollment e2 = enrollment(51L, student, cohort2, EnrollmentStatus.ACTIVE);

        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdWithCohortAndCourseOrderByEnrolledAtDesc(1L))
                .thenReturn(List.of(e1, e2));
        when(lessonProgressRepository.countCompletedByEnrollmentIds(List.of(50L, 51L)))
                .thenReturn(List.<Object[]>of(new Object[]{50L, 3L}));
        when(lessonRepository.countByCourseIds(java.util.Set.of(101L, 102L)))
                .thenReturn(List.of(new Object[]{101L, 3L}, new Object[]{102L, 4L}));

        List<MyEnrollmentResponse> res = service.getMyEnrollments("student@route.com");

        assertThat(res).hasSize(2);
        assertThat(res.get(0).courseTitle()).isEqualTo("Spring Boot");
        assertThat(res.get(0).progressPercentage()).isEqualTo(100);
        assertThat(res.get(1).courseTitle()).isEqualTo("Oracle SQL");
        assertThat(res.get(1).progressPercentage()).isZero();
    }

    @Test
    void myEnrollmentsReturnsEmptyListWhenNone() {
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.findByStudentIdWithCohortAndCourseOrderByEnrolledAtDesc(1L))
                .thenReturn(List.of());

        assertThat(service.getMyEnrollments("student@route.com")).isEmpty();
    }

    @Test
    void cohortRosterAllowsAdminAndOwningInstructorDeniesOthers() {
        Enrollment e = enrollment(50L, student, cohort, EnrollmentStatus.ACTIVE);
        when(cohortRepository.findByIdWithCourseAndInstructor(200L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("admin@route.com")).thenReturn(Optional.of(admin));
        when(userRepository.findByEmail("inst@route.com")).thenReturn(Optional.of(instructor));
        when(userRepository.findByEmail("inst2@route.com")).thenReturn(Optional.of(otherInstructor));
        when(enrollmentRepository.findByCohortIdWithStudent(200L, PageRequest.of(0, 10)))
                .thenReturn(new PageImpl<>(List.of(e)));

        PagedResponse<CohortRosterItemResponse> adminRoster = service.getCohortRoster(200L, 0, 10, "admin@route.com");
        PagedResponse<CohortRosterItemResponse> instRoster = service.getCohortRoster(200L, 0, 10, "inst@route.com");

        assertThat(adminRoster.items()).hasSize(1);
        assertThat(instRoster.items().get(0).email()).isEqualTo("student@route.com");

        assertThatThrownBy(() -> service.getCohortRoster(200L, 0, 10, "inst2@route.com"))
                .isInstanceOf(AccessDeniedException.class);
    }

    private static User user(Long id, String email, String name, Role role) {
        User u = new User();
        u.setId(id);
        u.setEmail(email);
        u.setFullName(name);
        u.setRole(role);
        return u;
    }

    private static Enrollment enrollment(Long id, User student, Cohort cohort, EnrollmentStatus status) {
        Enrollment e = new Enrollment();
        e.setId(id);
        e.setStudent(student);
        e.setCohort(cohort);
        e.setStatus(status);
        e.setEnrolledAt(LocalDateTime.now());
        return e;
    }
}
