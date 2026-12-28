package com.route.lms.notification.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.route.lms.certificate.event.CertificateIssued;
import com.route.lms.enrollment.event.EnrollmentConfirmed;
import com.route.lms.submission.event.SubmissionGraded;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/**
 * Failure-isolated outbound HTTP client for {@code notification-service}.
 *
 * <p>Uses Java's {@link HttpClient} with a 5-second timeout, a virtual-thread executor,
 * and a {@link Semaphore} limiting concurrent outbound calls to at most 5.
 */
@Slf4j
@Component
public class NotificationClient {

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);
    public static final int MAX_CONCURRENT_CALLS = 5;
    private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    private final String baseUrl;
    private final String internalApiKey;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final ExecutorService executor;
    private final Semaphore concurrencyGuard;
    private final Duration requestTimeout;

    @Autowired
    public NotificationClient(
            @Value("${app.notification.base-url}") String baseUrl,
            @Value("${app.notification.internal-api-key}") String internalApiKey,
            ObjectMapper objectMapper
    ) {
        this(
                baseUrl,
                internalApiKey,
                objectMapper,
                HttpClient.newBuilder().connectTimeout(DEFAULT_TIMEOUT).build(),
                Executors.newVirtualThreadPerTaskExecutor(),
                new Semaphore(MAX_CONCURRENT_CALLS),
                DEFAULT_TIMEOUT
        );
    }

    NotificationClient(
            String baseUrl,
            String internalApiKey,
            ObjectMapper objectMapper,
            HttpClient httpClient,
            ExecutorService executor,
            Semaphore concurrencyGuard,
            Duration requestTimeout
    ) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.internalApiKey = internalApiKey;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.executor = executor;
        this.concurrencyGuard = concurrencyGuard;
        this.requestTimeout = requestTimeout;
    }

    public CompletableFuture<Void> sendSubmissionGradedAsync(SubmissionGraded event) {
        Map<String, Object> wirePayload = new LinkedHashMap<>();
        wirePayload.put("type", "SUBMISSION_GRADED");
        wirePayload.put("userId", event.studentId());
        wirePayload.put("assignmentTitle", event.assignmentTitle());
        wirePayload.put("finalScore", event.finalScore());

        return CompletableFuture.runAsync(() -> dispatchSafely("SUBMISSION_GRADED", event.submissionId(), wirePayload), executor);
    }

    public CompletableFuture<Void> sendCertificateIssuedAsync(CertificateIssued event) {
        Map<String, Object> wirePayload = new LinkedHashMap<>();
        wirePayload.put("type", "CERTIFICATE_ISSUED");
        wirePayload.put("userId", event.studentId());
        wirePayload.put("courseTitle", event.courseTitle());
        wirePayload.put("verificationCode", event.verificationCode());

        return CompletableFuture.runAsync(() -> dispatchSafely("CERTIFICATE_ISSUED", event.certificateId(), wirePayload), executor);
    }

    public CompletableFuture<Void> sendEnrollmentConfirmedAsync(EnrollmentConfirmed event) {
        Map<String, Object> wirePayload = new LinkedHashMap<>();
        wirePayload.put("type", "ENROLLMENT_CONFIRMED");
        wirePayload.put("userId", event.studentId());
        wirePayload.put("courseTitle", event.courseTitle());
        wirePayload.put("cohortName", event.cohortName());

        return CompletableFuture.runAsync(() -> dispatchSafely("ENROLLMENT_CONFIRMED", event.enrollmentId(), wirePayload), executor);
    }

    private void dispatchSafely(String eventType, Long referenceId, Map<String, Object> payload) {
        boolean acquired = false;
        try {
            concurrencyGuard.acquire();
            acquired = true;

            String jsonBody = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/internal/notifications"))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .header(INTERNAL_KEY_HEADER, internalApiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("Notification dispatch returned HTTP {} for eventType={} referenceId={}",
                        response.statusCode(), eventType, referenceId);
            } else {
                log.info("Dispatched {} notification for referenceId={}", eventType, referenceId);
            }
        } catch (HttpTimeoutException ex) {
            log.warn("Notification dispatch timed out after {}s for eventType={} referenceId={}",
                    requestTimeout.toSeconds(), eventType, referenceId);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Notification dispatch interrupted for eventType={} referenceId={}", eventType, referenceId);
        } catch (IOException ex) {
            log.warn("Notification service unavailable for eventType={} referenceId={}: {}",
                    eventType, referenceId, ex.getMessage());
        } catch (RuntimeException ex) {
            log.warn("Unexpected error dispatching notification for eventType={} referenceId={}: {}",
                    eventType, referenceId, ex.getMessage());
        } finally {
            if (acquired) {
                concurrencyGuard.release();
            }
        }
    }

    @PreDestroy
    void shutdown() {
        executor.close();
    }
}
