package com.route.lms.testcontainers;

import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.enrollment.dto.EnrollmentResponse;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.event.EnrollmentConfirmed;
import com.route.lms.enrollment.service.EnrollmentService;
import com.route.lms.enrollment.service.EnrollmentTransactionService;
import com.route.lms.notification.client.NotificationClient;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Real Oracle 23ai Free concurrency and optimistic-locking acceptance tests for Phase 12.2
 * (Last-Seat Protection — Bonus 5).
 */
class LastSeatConcurrencyTestcontainersIT extends AbstractLmsTestcontainersIT {

    @Autowired private EnrollmentService enrollmentService;

    @MockitoSpyBean private EnrollmentTransactionService enrollmentTransactionService;
    @MockitoBean private NotificationClient notificationClient;

    private Course course;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        reset(notificationClient, enrollmentTransactionService);
        when(notificationClient.sendEnrollmentConfirmedAsync(any(EnrollmentConfirmed.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        User instructor = saveUser("Concurrency Instructor", "conc-inst@route.com", Role.INSTRUCTOR);
        course = new Course();
        course.setTitle("Oracle Concurrency Course");
        course.setDescription("Tests OPTIMISTIC_FORCE_INCREMENT on real Oracle 23ai Free");
        course.setLevel(CourseLevel.ADVANCED);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(instructor);
        course = courseRepository.saveAndFlush(course);
    }

    @AfterEach
    void tearDown() {
        reset(enrollmentTransactionService);
        cleanDatabase();
    }

    @Test
    void tenConcurrentEnrollmentsForOneLastSeatProduceExactlyOneSuccessAndNineCohortFullOnRealOracle() throws Exception {
        Cohort cohort = saveOpenCohort("Last-Seat Cohort", 1);
        assertThat(cohort.getVersion()).isZero();

        int threadCount = 10;
        List<String> studentEmails = new ArrayList<>();
        for (int i = 1; i <= threadCount; i++) {
            User student = saveUser("Student " + i, "race-student-" + i + "@route.com", Role.STUDENT);
            studentEmails.add(student.getEmail());
        }

        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);

        AtomicInteger successes = new AtomicInteger();
        AtomicInteger cohortFullConflicts = new AtomicInteger();
        List<Throwable> unexpectedErrors = java.util.Collections.synchronizedList(new ArrayList<>());

        List<Future<?>> futures = new ArrayList<>();
        for (String email : studentEmails) {
            futures.add(pool.submit(() -> {
                readyLatch.countDown();
                try {
                    assertThat(startLatch.await(15, TimeUnit.SECONDS)).isTrue();
                    EnrollmentResponse response = enrollmentService.enroll(cohort.getId(), email);
                    if (response != null && response.status() == EnrollmentStatus.ACTIVE) {
                        successes.incrementAndGet();
                    }
                } catch (ConflictException ex) {
                    if ("COHORT_FULL".equals(ex.getCode())) {
                        cohortFullConflicts.incrementAndGet();
                    } else {
                        unexpectedErrors.add(ex);
                    }
                } catch (Throwable t) {
                    unexpectedErrors.add(t);
                }
            }));
        }

        assertThat(readyLatch.await(15, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();

        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(15, TimeUnit.SECONDS)).isTrue();

        // Exact mandatory acceptance assertions
        assertThat(unexpectedErrors).isEmpty();
        assertThat(successes.get()).isEqualTo(1);
        assertThat(cohortFullConflicts.get()).isEqualTo(9);

        // Verify persisted Oracle state directly
        assertThat(enrollmentRepository.countByCohortIdAndStatus(cohort.getId(), EnrollmentStatus.ACTIVE)).isEqualTo(1L);
        assertThat(enrollmentRepository.count()).isEqualTo(1L);

        Cohort reloadedCohort = cohortRepository.findById(cohort.getId()).orElseThrow();
        assertThat(reloadedCohort.getVersion()).isGreaterThanOrEqualTo(1L);

        // Only the single committed enrollment may dispatch an AFTER_COMMIT notification
        verify(notificationClient, times(1)).sendEnrollmentConfirmedAsync(any(EnrollmentConfirmed.class));
    }

    @Test
    void retrySucceedsInFreshTransactionWhenSeatRemainsAvailableOnRealOracle() {
        Cohort cohort = saveOpenCohort("Two-Seat Retry Cohort", 2);
        User student1 = saveUser("Student One", "retry-s1@route.com", Role.STUDENT);
        User student2 = saveUser("Student Two", "retry-s2@route.com", Role.STUDENT);

        // Student 1 takes seat 1 normally (version 0 -> 1)
        enrollmentService.enroll(cohort.getId(), student1.getEmail());
        assertThat(cohortRepository.findById(cohort.getId()).orElseThrow().getVersion()).isEqualTo(1L);

        // Simulate deterministic optimistic conflict on Student 2's first attempt,
        // then let attempt 2 run in a fresh real Oracle transaction while 1 seat remains
        AtomicInteger attempts = new AtomicInteger();
        doAnswer(invocation -> {
            if (attempts.incrementAndGet() == 1) {
                throw new ObjectOptimisticLockingFailureException(Cohort.class, cohort.getId());
            }
            return invocation.callRealMethod();
        }).when(enrollmentTransactionService).enrollOnce(cohort.getId(), student2.getEmail());

        EnrollmentResponse response = enrollmentService.enroll(cohort.getId(), student2.getEmail());

        assertThat(response.status()).isEqualTo(EnrollmentStatus.ACTIVE);
        assertThat(attempts.get()).isEqualTo(2);
        assertThat(enrollmentRepository.countByCohortIdAndStatus(cohort.getId(), EnrollmentStatus.ACTIVE)).isEqualTo(2L);
        assertThat(cohortRepository.findById(cohort.getId()).orElseThrow().getVersion()).isEqualTo(2L);
        verify(notificationClient, times(2)).sendEnrollmentConfirmedAsync(any(EnrollmentConfirmed.class));
    }

    @Test
    void retryLimitStopsAfterTwoAttemptsAndEmitsZeroNotifications() {
        Cohort cohort = saveOpenCohort("Retry Limit Cohort", 5);
        User student = saveUser("Conflict Student", "limit-s@route.com", Role.STUDENT);

        doThrow(new ObjectOptimisticLockingFailureException(Cohort.class, cohort.getId()))
                .when(enrollmentTransactionService).enrollOnce(cohort.getId(), student.getEmail());

        assertThatThrownBy(() -> enrollmentService.enroll(cohort.getId(), student.getEmail()))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COHORT_FULL");

        verify(enrollmentTransactionService, times(2)).enrollOnce(cohort.getId(), student.getEmail());
        assertThat(enrollmentRepository.count()).isZero();
        verifyNoInteractions(notificationClient);
    }

    @Test
    void normalEnrollmentAndWithdrawnReactivationIncrementCohortVersionOnRealOracle() {
        Cohort cohort = saveOpenCohort("Version Lifecycle Cohort", 2);
        User student = saveUser("Lifecycle Student", "lifecycle-s@route.com", Role.STUDENT);

        assertThat(cohort.getVersion()).isZero();

        EnrollmentResponse enrolled = enrollmentService.enroll(cohort.getId(), student.getEmail());
        assertThat(cohortRepository.findById(cohort.getId()).orElseThrow().getVersion()).isEqualTo(1L);

        enrollmentService.withdraw(enrolled.id(), student.getEmail());
        assertThat(enrollmentRepository.countByCohortIdAndStatus(cohort.getId(), EnrollmentStatus.ACTIVE)).isZero();

        EnrollmentResponse reactivated = enrollmentService.enroll(cohort.getId(), student.getEmail());
        assertThat(reactivated.id()).isEqualTo(enrolled.id());
        assertThat(reactivated.status()).isEqualTo(EnrollmentStatus.ACTIVE);
        assertThat(cohortRepository.findById(cohort.getId()).orElseThrow().getVersion()).isEqualTo(2L);
    }

    private Cohort saveOpenCohort(String name, int capacity) {
        Cohort cohort = new Cohort();
        cohort.setCourse(course);
        cohort.setName(name);
        cohort.setStartDate(LocalDate.of(2027, 1, 1));
        cohort.setEndDate(LocalDate.of(2027, 6, 1));
        cohort.setCapacity(capacity);
        cohort.setStatus(CohortStatus.OPEN);
        return cohortRepository.saveAndFlush(cohort);
    }

    private User saveUser(String fullName, String email, Role role) {
        User u = new User();
        u.setFullName(fullName);
        u.setEmail(email);
        u.setPassword("$2a$10$abcdefghijklmnopqrstuuMZ9w3yJ8f7O0lWqR0XyZ1abcdEfGhi");
        u.setRole(role);
        return userRepository.saveAndFlush(u);
    }
}
