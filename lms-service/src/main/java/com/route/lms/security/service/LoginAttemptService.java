package com.route.lms.security.service;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks failed login attempts per normalized email address using an in-memory
 * {@link ConcurrentHashMap}. Locks an account for 15 minutes after 5 failed attempts
 * within a 15-minute window.
 *
 * <p>Note: State is stored in-memory and resets when the application restarts.
 */
@Service
public class LoginAttemptService {

    public static final int MAX_ATTEMPTS = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final ConcurrentHashMap<String, AttemptRecord> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginAttemptService(Clock clock) {
        this.clock = clock;
    }

    public boolean isBlocked(String email) {
        String key = normalizeEmail(email);
        if (key == null) {
            return false;
        }
        Instant now = clock.instant();
        AttemptRecord current = attempts.computeIfPresent(key, (k, existing) -> {
            if (isExpired(existing, now)) {
                return null;
            }
            return existing;
        });
        return current != null && current.lockUntil() != null && now.isBefore(current.lockUntil());
    }

    public void recordFailedAttempt(String email) {
        String key = normalizeEmail(email);
        if (key == null) {
            return;
        }
        Instant now = clock.instant();
        attempts.compute(key, (k, existing) -> {
            if (existing == null || isExpired(existing, now)) {
                return new AttemptRecord(1, now, null);
            }
            if (existing.lockUntil() != null && now.isBefore(existing.lockUntil())) {
                return existing;
            }
            int nextAttempts = existing.failedAttempts() + 1;
            Instant lockUntil = nextAttempts >= MAX_ATTEMPTS ? now.plus(LOCK_DURATION) : null;
            return new AttemptRecord(nextAttempts, existing.windowStart(), lockUntil);
        });
    }

    public void recordSuccess(String email) {
        String key = normalizeEmail(email);
        if (key != null) {
            attempts.remove(key);
        }
    }

    public int getFailedAttempts(String email) {
        String key = normalizeEmail(email);
        if (key == null) {
            return 0;
        }
        Instant now = clock.instant();
        AttemptRecord current = attempts.computeIfPresent(key, (k, existing) ->
                isExpired(existing, now) ? null : existing);
        return current != null ? current.failedAttempts() : 0;
    }

    private boolean isExpired(AttemptRecord record, Instant now) {
        if (record.lockUntil() != null) {
            return !now.isBefore(record.lockUntil());
        }
        return !now.isBefore(record.windowStart().plus(LOCK_DURATION));
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private record AttemptRecord(int failedAttempts, Instant windowStart, Instant lockUntil) {
    }
}
