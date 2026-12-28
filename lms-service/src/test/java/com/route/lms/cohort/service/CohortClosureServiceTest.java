package com.route.lms.cohort.service;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.certificate.entity.Certificate;
import com.route.lms.certificate.event.CertificateIssued;
import com.route.lms.certificate.repository.CertificateRepository;
import com.route.lms.certificate.service.VerificationCodeGenerator;
import com.route.lms.cohort.dto.CohortClosureResponse;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.course.entity.Course;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.entity.SubmissionStatus;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortClosureServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2027, 4, 1, 12, 0);
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

    @Mock private CohortRepository cohortRepository;
    @Mock private EnrollmentRepository enrollmentRepository;
    @Mock private AssignmentRepository assignmentRepository;
    @Mock private SubmissionRepository submissionRepository;
    @Mock private CertificateRepository certificateRepository;
    @Mock private VerificationCodeGenerator codeGenerator;
    @Mock private ApplicationEventPublisher eventPublisher;

    private CohortClosureService closureService;
    private Cohort cohort;
    private Assignment assignment;
    private User passedStudent;
    private User failedStudent;

    @BeforeEach
    void setUp() {
        closureService = new CohortClosureService(
                cohortRepository,
                enrollmentRepository,
                assignmentRepository,
                submissionRepository,
                certificateRepository,
                codeGenerator,
                eventPublisher,
                FIXED_CLOCK
        );

        Course course = new Course();
        course.setId(5L);
        course.setTitle("Spring Boot Mastery");

        cohort = new Cohort();
        cohort.setId(100L);
        cohort.setName("Spring Boot - Feb 2027");
        cohort.setCourse(course);
        cohort.setStatus(CohortStatus.IN_PROGRESS);

        assignment = new Assignment();
        assignment.setId(50L);
        assignment.setCohort(cohort);
        assignment.setMaxScore(100L);

        passedStudent = user(20L, "Ahmed Passed");
        failedStudent = user(21L, "Mona Failed");
    }

    @Test
    void closeCohortGradesActiveEnrollmentsIssuesCertificatesForPassedAndCompletesCohort() {
        Enrollment activePass = enrollment(1L, passedStudent, EnrollmentStatus.ACTIVE);
        Enrollment activeFail = enrollment(2L, failedStudent, EnrollmentStatus.ACTIVE);

        Submission passSub = gradedSubmission(assignment, passedStudent, "80.00");
        Submission failSub = gradedSubmission(assignment, failedStudent, "59.99");

        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(assignmentRepository.findByCohortId(100L)).thenReturn(List.of(assignment));
        when(submissionRepository.findByCohortIdWithAssignmentAndStudent(100L)).thenReturn(List.of(passSub, failSub));
        when(enrollmentRepository.findByCohortIdAndStatusWithStudent(100L, EnrollmentStatus.ACTIVE))
                .thenReturn(List.of(activePass, activeFail));
        when(enrollmentRepository.saveAndFlush(any(Enrollment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(certificateRepository.existsByEnrollmentId(1L)).thenReturn(false);
        when(codeGenerator.generate()).thenReturn("DUP12345", "UNIQ9876");
        when(certificateRepository.existsByVerificationCode("DUP12345")).thenReturn(true);
        when(certificateRepository.existsByVerificationCode("UNIQ9876")).thenReturn(false);
        when(certificateRepository.saveAndFlush(any(Certificate.class))).thenAnswer(inv -> inv.getArgument(0));
        when(cohortRepository.saveAndFlush(any(Cohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CohortClosureResponse response = closureService.closeCohort(100L);

        assertThat(activePass.getStatus()).isEqualTo(EnrollmentStatus.PASSED);
        assertThat(activePass.getFinalGrade()).isEqualByComparingTo("80.00");
        assertThat(activeFail.getStatus()).isEqualTo(EnrollmentStatus.FAILED);
        assertThat(activeFail.getFinalGrade()).isEqualByComparingTo("59.99");
        assertThat(cohort.getStatus()).isEqualTo(CohortStatus.COMPLETED);

        assertThat(response.status()).isEqualTo(CohortStatus.COMPLETED);
        assertThat(response.processedEnrollments()).isEqualTo(2);
        assertThat(response.passedCount()).isEqualTo(1);
        assertThat(response.failedCount()).isEqualTo(1);
        assertThat(response.certificatesIssued()).isEqualTo(1);

        verify(certificateRepository, times(1)).saveAndFlush(any(Certificate.class));
        verify(eventPublisher, times(1)).publishEvent(any(CertificateIssued.class));
    }

    @Test
    void missingCohortThrows404AndNonInProgressThrows409() {
        when(cohortRepository.findByIdWithCourseAndInstructor(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> closureService.closeCohort(999L))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getCode()).isEqualTo("COHORT_NOT_FOUND"));

        cohort.setStatus(CohortStatus.OPEN);
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        assertThatThrownBy(() -> closureService.closeCohort(100L))
                .isInstanceOf(ConflictException.class)
                .satisfies(ex -> assertThat(((ConflictException) ex).getCode()).isEqualTo("COHORT_NOT_IN_PROGRESS"));

        cohort.setStatus(CohortStatus.COMPLETED);
        assertThatThrownBy(() -> closureService.closeCohort(100L))
                .isInstanceOf(ConflictException.class);

        verifyNoInteractions(certificateRepository, eventPublisher);
    }

    @Test
    void emptyActiveEnrollmentsStillCompletesCohortCleanly() {
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(assignmentRepository.findByCohortId(100L)).thenReturn(List.of(assignment));
        when(submissionRepository.findByCohortIdWithAssignmentAndStudent(100L)).thenReturn(List.of());
        when(enrollmentRepository.findByCohortIdAndStatusWithStudent(100L, EnrollmentStatus.ACTIVE)).thenReturn(List.of());
        when(cohortRepository.saveAndFlush(any(Cohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CohortClosureResponse response = closureService.closeCohort(100L);

        assertThat(response.status()).isEqualTo(CohortStatus.COMPLETED);
        assertThat(response.processedEnrollments()).isZero();
        assertThat(response.certificatesIssued()).isZero();
        verifyNoInteractions(certificateRepository, eventPublisher);
    }

    private Enrollment enrollment(Long id, User student, EnrollmentStatus status) {
        Enrollment e = new Enrollment();
        e.setId(id);
        e.setStudent(student);
        e.setCohort(cohort);
        e.setStatus(status);
        return e;
    }

    private static Submission gradedSubmission(Assignment assignment, User student, String finalScore) {
        Submission s = new Submission();
        s.setAssignment(assignment);
        s.setStudent(student);
        s.setScore(new BigDecimal(finalScore));
        s.setFinalScore(new BigDecimal(finalScore));
        s.setStatus(SubmissionStatus.GRADED);
        return s;
    }

    private static User user(Long id, String fullName) {
        User u = new User();
        u.setId(id);
        u.setFullName(fullName);
        u.setRole(Role.STUDENT);
        return u;
    }
}
