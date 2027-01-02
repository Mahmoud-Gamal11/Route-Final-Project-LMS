package com.route.lms.enrollment.service;

import com.route.lms.common.exception.BusinessRuleException;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.enrollment.dto.EnrollmentResponse;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.progress.repository.LessonProgressRepository;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnrollmentOptimisticRetryTest {

    @Mock private EnrollmentTransactionService transactionService;
    @Mock private EnrollmentRepository enrollmentRepository;
    @Mock private CohortRepository cohortRepository;
    @Mock private UserRepository userRepository;
    @Mock private LessonProgressRepository lessonProgressRepository;
    @Mock private LessonRepository lessonRepository;

    private EnrollmentService service;
    private EnrollmentResponse sampleResponse;

    @BeforeEach
    void setUp() {
        service = new EnrollmentService(
                transactionService,
                enrollmentRepository,
                cohortRepository,
                userRepository,
                lessonProgressRepository,
                lessonRepository
        );
        sampleResponse = new EnrollmentResponse(
                10L, 1L, 200L, "Spring Boot - Feb 2027", "Spring Boot",
                EnrollmentStatus.ACTIVE, LocalDateTime.now()
        );
    }

    @Test
    void outerEnrollFacadeIsNonTransactionalWhileInnerAttemptIsTransactional() throws NoSuchMethodException {
        Method outerEnroll = EnrollmentService.class.getMethod("enroll", Long.class, String.class);
        Method innerEnrollOnce = EnrollmentTransactionService.class.getMethod("enrollOnce", Long.class, String.class);

        assertThat(outerEnroll.isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(innerEnrollOnce.isAnnotationPresent(Transactional.class)).isTrue();
    }

    @Test
    void optimisticConflictOnFirstAttemptRetriesExactlyOnceAndSucceeds() {
        when(transactionService.enrollOnce(200L, "student@route.com"))
                .thenThrow(new ObjectOptimisticLockingFailureException("Cohort", 200L))
                .thenReturn(sampleResponse);

        EnrollmentResponse result = service.enroll(200L, "student@route.com");

        assertThat(result).isEqualTo(sampleResponse);
        verify(transactionService, times(2)).enrollOnce(200L, "student@route.com");
    }

    @Test
    void optimisticConflictOnRetryReturnsCohortFullConflictWhenSeatFilled() {
        when(transactionService.enrollOnce(200L, "student@route.com"))
                .thenThrow(new ObjectOptimisticLockingFailureException("Cohort", 200L))
                .thenThrow(new ConflictException("COHORT_FULL", "Cohort has reached maximum capacity"));

        assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COHORT_FULL");

        verify(transactionService, times(2)).enrollOnce(200L, "student@route.com");
    }

    @Test
    void twoConsecutiveOptimisticConflictsStopAfterTwoAttemptsWithConflictException() {
        when(transactionService.enrollOnce(200L, "student@route.com"))
                .thenThrow(new ObjectOptimisticLockingFailureException("Cohort", 200L))
                .thenThrow(new ObjectOptimisticLockingFailureException("Cohort", 200L));

        assertThatThrownBy(() -> service.enroll(200L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COHORT_FULL");

        verify(transactionService, times(2)).enrollOnce(200L, "student@route.com");
    }

    @Test
    void businessExceptionsAreNeverRetried() {
        when(transactionService.enrollOnce(200L, "notopen@route.com"))
                .thenThrow(new ConflictException("COHORT_NOT_OPEN", "Cohort is not open"));
        when(transactionService.enrollOnce(200L, "already@route.com"))
                .thenThrow(new ConflictException("ALREADY_ENROLLED", "Already enrolled"));
        when(transactionService.enrollOnce(200L, "prereq@route.com"))
                .thenThrow(new BusinessRuleException("PREREQUISITE_NOT_MET", "Prerequisite not met"));
        when(transactionService.enrollOnce(200L, "full@route.com"))
                .thenThrow(new ConflictException("COHORT_FULL", "Cohort full"));

        assertThatThrownBy(() -> service.enroll(200L, "notopen@route.com")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.enroll(200L, "already@route.com")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.enroll(200L, "prereq@route.com")).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.enroll(200L, "full@route.com")).isInstanceOf(ConflictException.class);

        verify(transactionService, times(1)).enrollOnce(200L, "notopen@route.com");
        verify(transactionService, times(1)).enrollOnce(200L, "already@route.com");
        verify(transactionService, times(1)).enrollOnce(200L, "prereq@route.com");
        verify(transactionService, times(1)).enrollOnce(200L, "full@route.com");
    }

    @Test
    void unrelatedDataIntegrityViolationIsNeverRetried() {
        org.springframework.dao.DataIntegrityViolationException fkError =
                new org.springframework.dao.DataIntegrityViolationException("FK violation");
        when(transactionService.enrollOnce(200L, "fk@route.com")).thenThrow(fkError);

        assertThatThrownBy(() -> service.enroll(200L, "fk@route.com"))
                .isSameAs(fkError);

        verify(transactionService, times(1)).enrollOnce(200L, "fk@route.com");
    }
}
