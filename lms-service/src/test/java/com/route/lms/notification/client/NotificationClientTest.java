package com.route.lms.notification.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.route.lms.certificate.event.CertificateIssued;
import com.route.lms.enrollment.event.EnrollmentConfirmed;
import com.route.lms.submission.event.SubmissionGraded;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationClientTest {

    @Mock
    private HttpClient httpClient;

    private ExecutorService executor;
    private NotificationClient client;
    private SubmissionGraded sampleEvent;

    @BeforeEach
    void setUp() {
        executor = Executors.newVirtualThreadPerTaskExecutor();
        client = new NotificationClient(
                "http://localhost:8081",
                "secret-internal-key",
                new ObjectMapper(),
                httpClient,
                executor,
                new Semaphore(NotificationClient.MAX_CONCURRENT_CALLS),
                Duration.ofSeconds(5)
        );
        sampleEvent = new SubmissionGraded(900L, 20L, 50L, "Assignment 1", new BigDecimal("85.00"));
    }

    @AfterEach
    void tearDown() {
        executor.close();
    }

    @Test
    @SuppressWarnings("unchecked")
    void successfulDispatchSendsExpectedHeaderUrlAndTimeout() throws Exception {
        HttpResponse<String> okResponse = mock(HttpResponse.class);
        when(okResponse.statusCode()).thenReturn(201);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(okResponse);

        client.sendSubmissionGradedAsync(sampleEvent).get(5, TimeUnit.SECONDS);

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        HttpRequest sent = captor.getValue();
        assertThat(sent.uri().toString()).isEqualTo("http://localhost:8081/internal/notifications");
        assertThat(sent.headers().firstValue("X-Internal-Key")).contains("secret-internal-key");
        assertThat(sent.timeout()).contains(Duration.ofSeconds(5));
    }

    @Test
    @SuppressWarnings("unchecked")
    void httpErrorStatusIsIsolatedAndDoesNotThrow() throws Exception {
        HttpResponse<String> errorResponse = mock(HttpResponse.class);
        when(errorResponse.statusCode()).thenReturn(500);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(errorResponse);

        assertThatCode(() -> client.sendSubmissionGradedAsync(sampleEvent).get(5, TimeUnit.SECONDS))
                .doesNotThrowAnyException();
    }

    @Test
    @SuppressWarnings("unchecked")
    void timeoutExceptionIsIsolatedAndDoesNotThrow() throws Exception {
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new HttpTimeoutException("request timed out"));

        assertThatCode(() -> client.sendSubmissionGradedAsync(sampleEvent).get(5, TimeUnit.SECONDS))
                .doesNotThrowAnyException();
    }

    @Test
    @SuppressWarnings("unchecked")
    void serviceUnavailableIoExceptionIsIsolatedAndDoesNotThrow() throws Exception {
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new ConnectException("Connection refused"));

        assertThatCode(() -> client.sendSubmissionGradedAsync(sampleEvent).get(5, TimeUnit.SECONDS))
                .doesNotThrowAnyException();
    }

    @Test
    @SuppressWarnings("unchecked")
    void outboundCallsNeverExceedMaxConcurrencyOfFive() throws Exception {
        AtomicInteger active = new AtomicInteger(0);
        AtomicInteger maxObserved = new AtomicInteger(0);
        CountDownLatch fiveEntered = new CountDownLatch(5);
        CountDownLatch releaseGate = new CountDownLatch(1);

        HttpResponse<String> okResponse = mock(HttpResponse.class);
        when(okResponse.statusCode()).thenReturn(201);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenAnswer(inv -> {
                    int current = active.incrementAndGet();
                    maxObserved.accumulateAndGet(current, Math::max);
                    fiveEntered.countDown();
                    releaseGate.await(5, TimeUnit.SECONDS);
                    active.decrementAndGet();
                    return okResponse;
                });

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            futures.add(client.sendSubmissionGradedAsync(sampleEvent));
        }

        assertThat(fiveEntered.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(maxObserved.get()).isLessThanOrEqualTo(5);

        releaseGate.countDown();
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(5, TimeUnit.SECONDS);
        assertThat(maxObserved.get()).isEqualTo(5);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendCertificateIssuedAsyncSendsExpectedHeaderUrlAndTimeout() throws Exception {
        HttpResponse<String> okResponse = mock(HttpResponse.class);
        when(okResponse.statusCode()).thenReturn(201);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(okResponse);

        CertificateIssued event = new CertificateIssued(77L, 10L, 20L, "Spring Boot Mastery", "AB12CD34");
        client.sendCertificateIssuedAsync(event).get(5, TimeUnit.SECONDS);

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        HttpRequest sent = captor.getValue();
        assertThat(sent.uri().toString()).isEqualTo("http://localhost:8081/internal/notifications");
        assertThat(sent.headers().firstValue("X-Internal-Key")).contains("secret-internal-key");
        assertThat(sent.timeout()).contains(Duration.ofSeconds(5));
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendEnrollmentConfirmedAsyncSendsExpectedHeaderUrlAndTimeout() throws Exception {
        HttpResponse<String> okResponse = mock(HttpResponse.class);
        when(okResponse.statusCode()).thenReturn(201);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(okResponse);

        EnrollmentConfirmed event = new EnrollmentConfirmed(
                55L, 20L, "Ahmed Student", "ahmed@route.com", 10L, "Spring Boot - Feb 2027", "Spring Boot Mastery"
        );
        client.sendEnrollmentConfirmedAsync(event).get(5, TimeUnit.SECONDS);

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        HttpRequest sent = captor.getValue();
        assertThat(sent.uri().toString()).isEqualTo("http://localhost:8081/internal/notifications");
        assertThat(sent.headers().firstValue("X-Internal-Key")).contains("secret-internal-key");
        assertThat(sent.timeout()).contains(Duration.ofSeconds(5));
    }
}
