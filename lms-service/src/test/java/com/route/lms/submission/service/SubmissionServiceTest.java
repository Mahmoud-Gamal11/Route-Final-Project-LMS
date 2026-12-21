package com.route.lms.submission.service;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.common.exception.BusinessRuleException;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.course.entity.Course;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.submission.dto.CreateSubmissionRequest;
import com.route.lms.submission.dto.GradeSubmissionRequest;
import com.route.lms.submission.dto.SubmissionResponse;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;
import com.route.lms.submission.event.SubmissionGraded;
import com.route.lms.submission.policy.FixedPenaltyStrategy;
import com.route.lms.submission.policy.LatePolicyStrategyFactory;
import com.route.lms.submission.policy.RejectLateStrategy;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SubmissionServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2027, 2, 16, 12, 0, 0);
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

    @Mock
    private SubmissionRepository submissionRepository;

    @Mock
    private AssignmentRepository assignmentRepository;

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private LatePolicyStrategyFactory strategyFactory;
    private SubmissionService submissionService;

    private User student;
    private User otherStudent;
    private User ownerInstructor;
    private User otherInstructor;
    private User admin;
    private Cohort cohort;
    private Assignment assignment;

    @BeforeEach
    void setUp() {
        strategyFactory = new LatePolicyStrategyFactory(new RejectLateStrategy(), new FixedPenaltyStrategy());
        submissionService = new SubmissionService(
                submissionRepository,
                assignmentRepository,
                enrollmentRepository,
                userRepository,
                strategyFactory,
                eventPublisher,
                FIXED_CLOCK
        );

        student = user(20L, "student@route.com", "Ahmed Student", Role.STUDENT);
        otherStudent = user(21L, "other-student@route.com", "Mona Student", Role.STUDENT);
        ownerInstructor = user(10L, "instructor@route.com", "Owner Instructor", Role.INSTRUCTOR);
        otherInstructor = user(11L, "other-instructor@route.com", "Other Instructor", Role.INSTRUCTOR);
        admin = user(1L, "admin@route.com", "Admin User", Role.ADMIN);

        Course course = new Course();
        course.setId(5L);
        course.setTitle("Spring Boot Mastery");
        course.setInstructor(ownerInstructor);

        cohort = new Cohort();
        cohort.setId(100L);
        cohort.setCourse(course);

        assignment = new Assignment();
        assignment.setId(50L);
        assignment.setTitle("Assignment 1");
        assignment.setCohort(cohort);
        assignment.setMaxScore(100L);
        assignment.setDueAt(NOW.plusDays(1));
        assignment.setLatePolicy(LatePolicy.REJECT_LATE);
    }

    @Test
    void validActiveStudentOnTimeRejectLateSubmissionSucceeds() {
        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(20L, 100L, EnrollmentStatus.ACTIVE))
                .thenReturn(true);
        when(submissionRepository.existsByAssignmentIdAndStudentId(50L, 20L)).thenReturn(false);
        when(submissionRepository.saveAndFlush(any(Submission.class))).thenAnswer(inv -> {
            Submission s = inv.getArgument(0);
            s.setId(900L);
            return s;
        });

        SubmissionResponse response = submissionService.submit(
                50L,
                new CreateSubmissionRequest("  My assignment solution  "),
                "student@route.com"
        );

        ArgumentCaptor<Submission> captor = ArgumentCaptor.forClass(Submission.class);
        verify(submissionRepository).saveAndFlush(captor.capture());

        Submission persisted = captor.getValue();
        assertThat(persisted.getAssignment()).isSameAs(assignment);
        assertThat(persisted.getStudent()).isSameAs(student);
        assertThat(persisted.getContent()).isEqualTo("  My assignment solution  ");
        assertThat(persisted.getLate()).isFalse();
        assertThat(persisted.getStatus()).isEqualTo(SubmissionStatus.SUBMITTED);
        assertThat(persisted.getScore()).isNull();
        assertThat(persisted.getFinalScore()).isNull();

        assertThat(response.id()).isEqualTo(900L);
        assertThat(response.assignmentId()).isEqualTo(50L);
        assertThat(response.studentId()).isEqualTo(20L);
        assertThat(response.late()).isFalse();
        assertThat(response.status()).isEqualTo(SubmissionStatus.SUBMITTED);
    }

    @Test
    void rejectLateAfterDeadlineThrowsDeadlinePassed422() {
        assignment.setDueAt(NOW.minusMinutes(5));
        assignment.setLatePolicy(LatePolicy.REJECT_LATE);

        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(20L, 100L, EnrollmentStatus.ACTIVE))
                .thenReturn(true);
        when(submissionRepository.existsByAssignmentIdAndStudentId(50L, 20L)).thenReturn(false);

        assertThatThrownBy(() -> submissionService.submit(
                50L, new CreateSubmissionRequest("Late content"), "student@route.com"))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(ex -> assertThat(((BusinessRuleException) ex).getCode()).isEqualTo("DEADLINE_PASSED"));
    }

    @Test
    void fixedPenaltyLateSubmissionIsAcceptedAndMarkedLate() {
        assignment.setDueAt(NOW.minusHours(3));
        assignment.setLatePolicy(LatePolicy.FIXED_PENALTY);
        assignment.setPenaltyPercent(10);

        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(20L, 100L, EnrollmentStatus.ACTIVE))
                .thenReturn(true);
        when(submissionRepository.existsByAssignmentIdAndStudentId(50L, 20L)).thenReturn(false);
        when(submissionRepository.saveAndFlush(any(Submission.class))).thenAnswer(inv -> {
            Submission s = inv.getArgument(0);
            s.setId(901L);
            return s;
        });

        SubmissionResponse response = submissionService.submit(
                50L, new CreateSubmissionRequest("Late fixed penalty content"), "student@route.com");

        assertThat(response.id()).isEqualTo(901L);
        assertThat(response.late()).isTrue();
        assertThat(response.finalScore()).isNull();
        assertThat(response.status()).isEqualTo(SubmissionStatus.SUBMITTED);
    }

    @Test
    void studentWithoutActiveEnrollmentOrWithdrawnIsRejectedWith403() {
        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(20L, 100L, EnrollmentStatus.ACTIVE))
                .thenReturn(false);

        assertThatThrownBy(() -> submissionService.submit(
                50L, new CreateSubmissionRequest("Content"), "student@route.com"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(submissionRepository);
    }

    @Test
    void duplicateSubmissionThrowsConflictException409() {
        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(20L, 100L, EnrollmentStatus.ACTIVE))
                .thenReturn(true);
        when(submissionRepository.existsByAssignmentIdAndStudentId(50L, 20L)).thenReturn(true);

        assertThatThrownBy(() -> submissionService.submit(
                50L, new CreateSubmissionRequest("Duplicate content"), "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .satisfies(ex -> assertThat(((ConflictException) ex).getCode()).isEqualTo("DUPLICATE_SUBMISSION"));
    }

    @Test
    void concurrentDuplicateConstraintViolationTranslatesToConflictException409() {
        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(20L, 100L, EnrollmentStatus.ACTIVE))
                .thenReturn(true);
        when(submissionRepository.existsByAssignmentIdAndStudentId(50L, 20L)).thenReturn(false);

        ConstraintViolationException hibernateCve = new ConstraintViolationException(
                "unique violation",
                new SQLException("ORA-00001: unique constraint (LMS.UQ_SUBMISSIONS_ASSIGN_STUDENT) violated", "23000", 1),
                "UQ_SUBMISSIONS_ASSIGN_STUDENT"
        );
        when(submissionRepository.saveAndFlush(any(Submission.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate", hibernateCve));

        assertThatThrownBy(() -> submissionService.submit(
                50L, new CreateSubmissionRequest("Race content"), "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .satisfies(ex -> assertThat(((ConflictException) ex).getCode()).isEqualTo("DUPLICATE_SUBMISSION"));
    }

    @Test
    void unrelatedDataIntegrityViolationPropagatesWithoutMaskingAsDuplicateSubmission() {
        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(20L, 100L, EnrollmentStatus.ACTIVE))
                .thenReturn(true);
        when(submissionRepository.existsByAssignmentIdAndStudentId(50L, 20L)).thenReturn(false);

        ConstraintViolationException fkViolation = new ConstraintViolationException(
                "foreign key violation",
                new SQLException("ORA-02291: integrity constraint (LMS.FK_SUBMISSIONS_ASSIGNMENT) violated", "23000", 2291),
                "FK_SUBMISSIONS_ASSIGNMENT"
        );
        when(submissionRepository.saveAndFlush(any(Submission.class)))
                .thenThrow(new DataIntegrityViolationException("fk violation", fkViolation));

        assertThatThrownBy(() -> submissionService.submit(
                50L, new CreateSubmissionRequest("Valid content"), "student@route.com"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .isNotInstanceOf(ConflictException.class);
    }

    @Test
    void unrelatedUniqueNotNullAndNumericOverflowViolationsAreNotMaskedAsDuplicateSubmission() {
        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(20L, 100L, EnrollmentStatus.ACTIVE))
                .thenReturn(true);
        when(submissionRepository.existsByAssignmentIdAndStudentId(50L, 20L)).thenReturn(false);

        DataIntegrityViolationException unrelatedUnique = new DataIntegrityViolationException(
                "other unique",
                new ConstraintViolationException(
                        "unique",
                        new SQLException("ORA-00001: unique constraint (LMS.UQ_OTHER_TABLE_COL) violated", "23000", 1),
                        "UQ_OTHER_TABLE_COL"
                )
        );
        DataIntegrityViolationException bareOra00001WithoutConstraint = new DataIntegrityViolationException(
                "bare unique",
                new SQLException(null, "23000", 1)
        );
        DataIntegrityViolationException notNullViolation = new DataIntegrityViolationException(
                "not null",
                new SQLException("ORA-01400: cannot insert NULL into (\"LMS\".\"SUBMISSIONS\".\"CONTENT\")", "23000", 1400)
        );
        DataIntegrityViolationException numericOverflow = new DataIntegrityViolationException(
                "overflow",
                new SQLException("ORA-01438: value larger than specified precision allowed for this column", "22003", 1438)
        );

        for (DataIntegrityViolationException ex : new DataIntegrityViolationException[]{
                unrelatedUnique, bareOra00001WithoutConstraint, notNullViolation, numericOverflow
        }) {
            when(submissionRepository.saveAndFlush(any(Submission.class))).thenThrow(ex);
            assertThatThrownBy(() -> submissionService.submit(
                    50L, new CreateSubmissionRequest("Valid content"), "student@route.com"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .isNotInstanceOf(ConflictException.class);
        }
    }

    @Test
    void leadingTrailingWhitespaceAndMultilineContentArePreservedExactly() {
        String multilineWithWhitespace = "  \tpublic class Main {\n    // indented line\n  }\n  ";
        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(20L, 100L, EnrollmentStatus.ACTIVE))
                .thenReturn(true);
        when(submissionRepository.existsByAssignmentIdAndStudentId(50L, 20L)).thenReturn(false);
        when(submissionRepository.saveAndFlush(any(Submission.class))).thenAnswer(inv -> {
            Submission s = inv.getArgument(0);
            s.setId(902L);
            return s;
        });

        SubmissionResponse response = submissionService.submit(
                50L, new CreateSubmissionRequest(multilineWithWhitespace), "student@route.com");

        assertThat(response.content()).isEqualTo(multilineWithWhitespace);
    }

    @Test
    void whitespaceOnlyContentIsRejectedWithIllegalArgumentException() {
        assertThatThrownBy(() -> submissionService.submit(
                50L, new CreateSubmissionRequest("   \t\n  "), "student@route.com"))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(assignmentRepository, submissionRepository);
    }

    @Test
    void submissionExactlyAtDueAtBoundaryIsOnTimeForBothPolicies() {
        assignment.setDueAt(NOW);
        assignment.setLatePolicy(LatePolicy.REJECT_LATE);
        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(enrollmentRepository.existsByStudentIdAndCohortIdAndStatus(20L, 100L, EnrollmentStatus.ACTIVE))
                .thenReturn(true);
        when(submissionRepository.existsByAssignmentIdAndStudentId(50L, 20L)).thenReturn(false);
        when(submissionRepository.saveAndFlush(any(Submission.class))).thenAnswer(inv -> {
            Submission s = inv.getArgument(0);
            s.setId(903L);
            return s;
        });

        SubmissionResponse rejectLateBoundary = submissionService.submit(
                50L, new CreateSubmissionRequest("Boundary REJECT_LATE"), "student@route.com");
        assertThat(rejectLateBoundary.late()).isFalse();

        assignment.setLatePolicy(LatePolicy.FIXED_PENALTY);
        assignment.setPenaltyPercent(10);
        SubmissionResponse fixedPenaltyBoundary = submissionService.submit(
                50L, new CreateSubmissionRequest("Boundary FIXED_PENALTY"), "student@route.com");
        assertThat(fixedPenaltyBoundary.late()).isFalse();
    }

    @Test
    void missingAssignmentThrowsResourceNotFoundException404() {
        when(assignmentRepository.findByIdWithCohortAndCourse(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> submissionService.submit(
                999L, new CreateSubmissionRequest("Content"), "student@route.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getCode()).isEqualTo("ASSIGNMENT_NOT_FOUND"));

        verifyNoInteractions(submissionRepository);
    }

    @Test
    void instructorCannotSubmitAsStudent() {
        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("instructor@route.com")).thenReturn(Optional.of(ownerInstructor));

        assertThatThrownBy(() -> submissionService.submit(
                50L, new CreateSubmissionRequest("Content"), "instructor@route.com"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(submissionRepository);
    }

    @Test
    void adminCannotSubmitAsStudent() {
        when(assignmentRepository.findByIdWithCohortAndCourse(50L)).thenReturn(Optional.of(assignment));
        when(userRepository.findByEmail("admin@route.com")).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> submissionService.submit(
                50L, new CreateSubmissionRequest("Content"), "admin@route.com"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(submissionRepository);
    }

    @Test
    void getSubmissionAllowsAuthorStudentOwningInstructorAndAdmin() {
        Submission existing = existingSubmission(900L);
        when(submissionRepository.findByIdWithDetails(900L)).thenReturn(Optional.of(existing));

        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        assertThat(submissionService.getSubmission(900L, "student@route.com").id()).isEqualTo(900L);

        when(userRepository.findByEmail("instructor@route.com")).thenReturn(Optional.of(ownerInstructor));
        assertThat(submissionService.getSubmission(900L, "instructor@route.com").id()).isEqualTo(900L);

        when(userRepository.findByEmail("admin@route.com")).thenReturn(Optional.of(admin));
        assertThat(submissionService.getSubmission(900L, "admin@route.com").id()).isEqualTo(900L);
    }

    @Test
    void getSubmissionHidesExistenceWith404ForOtherStudentAndOtherInstructor() {
        Submission existing = existingSubmission(900L);
        when(submissionRepository.findByIdWithDetails(900L)).thenReturn(Optional.of(existing));

        when(userRepository.findByEmail("other-student@route.com")).thenReturn(Optional.of(otherStudent));
        assertThatThrownBy(() -> submissionService.getSubmission(900L, "other-student@route.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getCode()).isEqualTo("SUBMISSION_NOT_FOUND"));

        when(userRepository.findByEmail("other-instructor@route.com")).thenReturn(Optional.of(otherInstructor));
        assertThatThrownBy(() -> submissionService.getSubmission(900L, "other-instructor@route.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getCode()).isEqualTo("SUBMISSION_NOT_FOUND"));
    }

    @Test
    void getSubmissionForNonExistentIdThrows404() {
        when(submissionRepository.findByIdWithDetails(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> submissionService.getSubmission(404L, "student@route.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getCode()).isEqualTo("SUBMISSION_NOT_FOUND"));
    }

    @Test
    void gradeSubmissionByOwningInstructorOnTimePersistsAndPublishesEvent() {
        Submission existing = existingSubmission(900L);
        existing.setLate(false);
        when(submissionRepository.findByIdWithDetails(900L)).thenReturn(Optional.of(existing));
        when(userRepository.findByEmail("instructor@route.com")).thenReturn(Optional.of(ownerInstructor));
        when(submissionRepository.saveAndFlush(any(Submission.class))).thenAnswer(inv -> inv.getArgument(0));

        SubmissionResponse response = submissionService.gradeSubmission(
                900L,
                new GradeSubmissionRequest(new BigDecimal("88.50"), "Great job!"),
                "instructor@route.com"
        );

        assertThat(response.score()).isEqualByComparingTo("88.50");
        assertThat(response.finalScore()).isEqualByComparingTo("88.50");
        assertThat(response.feedback()).isEqualTo("Great job!");
        assertThat(response.status()).isEqualTo(SubmissionStatus.GRADED);

        ArgumentCaptor<SubmissionGraded> eventCaptor = ArgumentCaptor.forClass(SubmissionGraded.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        SubmissionGraded published = eventCaptor.getValue();
        assertThat(published.submissionId()).isEqualTo(900L);
        assertThat(published.studentId()).isEqualTo(20L);
        assertThat(published.assignmentId()).isEqualTo(50L);
        assertThat(published.assignmentTitle()).isEqualTo("Assignment 1");
        assertThat(published.finalScore()).isEqualByComparingTo("88.50");
    }

    @Test
    void gradeSubmissionLateUnderFixedPenaltyAppliesPenaltyAndAllowsRegrading() {
        assignment.setLatePolicy(LatePolicy.FIXED_PENALTY);
        assignment.setPenaltyPercent(10);
        Submission existing = existingSubmission(900L);
        existing.setLate(true);
        existing.setStatus(SubmissionStatus.GRADED);
        existing.setScore(new BigDecimal("50.00"));
        existing.setFinalScore(new BigDecimal("45.00"));

        when(submissionRepository.findByIdWithDetails(900L)).thenReturn(Optional.of(existing));
        when(userRepository.findByEmail("instructor@route.com")).thenReturn(Optional.of(ownerInstructor));
        when(submissionRepository.saveAndFlush(any(Submission.class))).thenAnswer(inv -> inv.getArgument(0));

        SubmissionResponse response = submissionService.gradeSubmission(
                900L,
                new GradeSubmissionRequest(new BigDecimal("90.00"), "Updated grade"),
                "instructor@route.com"
        );

        assertThat(response.score()).isEqualByComparingTo("90.00");
        assertThat(response.finalScore()).isEqualByComparingTo("81.00");
        assertThat(response.feedback()).isEqualTo("Updated grade");
        assertThat(response.status()).isEqualTo(SubmissionStatus.GRADED);
        verify(eventPublisher).publishEvent(any(SubmissionGraded.class));
    }

    @Test
    void gradeSubmissionRejectsNonOwnerInstructorStudentAndAdminWith403AndNoEvent() {
        Submission existing = existingSubmission(900L);
        when(submissionRepository.findByIdWithDetails(900L)).thenReturn(Optional.of(existing));

        GradeSubmissionRequest req = new GradeSubmissionRequest(new BigDecimal("80.00"), "Feedback");

        when(userRepository.findByEmail("other-instructor@route.com")).thenReturn(Optional.of(otherInstructor));
        assertThatThrownBy(() -> submissionService.gradeSubmission(900L, req, "other-instructor@route.com"))
                .isInstanceOf(AccessDeniedException.class);

        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        assertThatThrownBy(() -> submissionService.gradeSubmission(900L, req, "student@route.com"))
                .isInstanceOf(AccessDeniedException.class);

        when(userRepository.findByEmail("admin@route.com")).thenReturn(Optional.of(admin));
        assertThatThrownBy(() -> submissionService.gradeSubmission(900L, req, "admin@route.com"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(eventPublisher);
    }

    @Test
    void gradeSubmissionRejectsMissingSubmissionAndInvalidScoresWithoutPublishingEvent() {
        when(submissionRepository.findByIdWithDetails(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> submissionService.gradeSubmission(
                404L, new GradeSubmissionRequest(new BigDecimal("50.00"), "ok"), "instructor@route.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getCode()).isEqualTo("SUBMISSION_NOT_FOUND"));

        Submission existing = existingSubmission(900L);
        when(submissionRepository.findByIdWithDetails(900L)).thenReturn(Optional.of(existing));
        when(userRepository.findByEmail("instructor@route.com")).thenReturn(Optional.of(ownerInstructor));

        assertThatThrownBy(() -> submissionService.gradeSubmission(
                900L, new GradeSubmissionRequest(null, "null score"), "instructor@route.com"))
                .isInstanceOf(BusinessRuleException.class);

        assertThatThrownBy(() -> submissionService.gradeSubmission(
                900L, new GradeSubmissionRequest(new BigDecimal("-0.01"), "negative"), "instructor@route.com"))
                .isInstanceOf(BusinessRuleException.class);

        assertThatThrownBy(() -> submissionService.gradeSubmission(
                900L, new GradeSubmissionRequest(new BigDecimal("100.01"), "exceeds max"), "instructor@route.com"))
                .isInstanceOf(BusinessRuleException.class)
                .satisfies(ex -> assertThat(((BusinessRuleException) ex).getCode()).isEqualTo("SCORE_EXCEEDS_MAX"));

        verifyNoInteractions(eventPublisher);
    }

    private Submission existingSubmission(Long id) {
        Submission s = new Submission();
        s.setId(id);
        s.setAssignment(assignment);
        s.setStudent(student);
        s.setContent("Submitted work");
        s.setSubmittedAt(NOW);
        s.setLate(false);
        s.setStatus(SubmissionStatus.SUBMITTED);
        return s;
    }

    private static User user(Long id, String email, String fullName, Role role) {
        User u = new User();
        u.setId(id);
        u.setEmail(email);
        u.setFullName(fullName);
        u.setRole(role);
        return u;
    }
}
