package com.route.lms.security.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptServiceTest {

    private MutableClock clock;
    private LoginAttemptService loginAttemptService;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-18T10:00:00Z"));
        loginAttemptService = new LoginAttemptService(clock);
    }

    @Test
    void firstFailedAttemptRecordsOneAttemptAndDoesNotLock() {
        loginAttemptService.recordFailedAttempt("user@example.com");

        assertThat(loginAttemptService.getFailedAttempts("user@example.com")).isEqualTo(1);
        assertThat(loginAttemptService.isBlocked("user@example.com")).isFalse();
    }

    @Test
    void fourFailedAttemptsDoNotLockAccount() {
        for (int i = 0; i < 4; i++) {
            loginAttemptService.recordFailedAttempt("user@example.com");
        }

        assertThat(loginAttemptService.getFailedAttempts("user@example.com")).isEqualTo(4);
        assertThat(loginAttemptService.isBlocked("user@example.com")).isFalse();
    }

    @Test
    void fifthFailedAttemptLocksAccount() {
        for (int i = 0; i < 5; i++) {
            loginAttemptService.recordFailedAttempt("user@example.com");
        }

        assertThat(loginAttemptService.getFailedAttempts("user@example.com")).isEqualTo(5);
        assertThat(loginAttemptService.isBlocked(" USER@Example.com ")).isTrue();
    }

    @Test
    void lockExpiresAfter15Minutes() {
        for (int i = 0; i < 5; i++) {
            loginAttemptService.recordFailedAttempt("user@example.com");
        }
        assertThat(loginAttemptService.isBlocked("user@example.com")).isTrue();

        clock.advance(Duration.ofMinutes(14).plusSeconds(59));
        assertThat(loginAttemptService.isBlocked("user@example.com")).isTrue();

        clock.advance(Duration.ofSeconds(1));
        assertThat(loginAttemptService.isBlocked("user@example.com")).isFalse();
        assertThat(loginAttemptService.getFailedAttempts("user@example.com")).isZero();
    }

    @Test
    void successfulLoginResetsAttempts() {
        for (int i = 0; i < 4; i++) {
            loginAttemptService.recordFailedAttempt("user@example.com");
        }
        assertThat(loginAttemptService.getFailedAttempts("user@example.com")).isEqualTo(4);

        loginAttemptService.recordSuccess("user@example.com");

        assertThat(loginAttemptService.getFailedAttempts("user@example.com")).isZero();
        assertThat(loginAttemptService.isBlocked("user@example.com")).isFalse();
    }

    @Test
    void concurrentFailedAttemptsAreHandledSafely() throws Exception {
        int threads = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                loginAttemptService.recordFailedAttempt("concurrent@example.com");
                return null;
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<?> future : futures) {
            future.get(5, TimeUnit.SECONDS);
        }
        executor.shutdown();

        assertThat(loginAttemptService.isBlocked("concurrent@example.com")).isTrue();
        assertThat(loginAttemptService.getFailedAttempts("concurrent@example.com"))
                .isEqualTo(LoginAttemptService.MAX_ATTEMPTS);
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        private void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
