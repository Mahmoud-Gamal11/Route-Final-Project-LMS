package com.route.lms.common.aspect;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SlowServiceMethodAspectTest {

    private Logger aspectLogger;
    private ListAppender<ILoggingEvent> listAppender;

    @BeforeEach
    void setUp() {
        aspectLogger = (Logger) LoggerFactory.getLogger(SlowServiceMethodAspect.class);
        listAppender = new ListAppender<>();
        listAppender.start();
        aspectLogger.addAppender(listAppender);
    }

    @AfterEach
    void tearDown() {
        aspectLogger.detachAppender(listAppender);
    }

    @Test
    void logsWarningWhenServiceMethodExceeds500Ms() throws Throwable {
        long[] timestamps = {1_000_000_000L, 1_650_000_000L}; // 650 ms
        AtomicInteger idx = new AtomicInteger();
        SlowServiceMethodAspect aspect = new SlowServiceMethodAspect(() -> timestamps[idx.getAndIncrement()]);

        ProceedingJoinPoint joinPoint = mockJoinPoint("CourseService.getCourseDetails(..)", "ok");

        Object result = aspect.logSlowServiceMethods(joinPoint);

        assertThat(result).isEqualTo("ok");
        assertThat(listAppender.list).hasSize(1);
        assertThat(listAppender.list.get(0).getLevel()).isEqualTo(Level.WARN);
        assertThat(listAppender.list.get(0).getFormattedMessage())
                .contains("CourseService.getCourseDetails(..)")
                .contains("650 ms");
    }

    @Test
    void doesNotLogWhenServiceMethodWithin500Ms() throws Throwable {
        long[] timestamps = {1_000_000_000L, 1_500_000_000L}; // exactly 500 ms
        AtomicInteger idx = new AtomicInteger();
        SlowServiceMethodAspect aspect = new SlowServiceMethodAspect(() -> timestamps[idx.getAndIncrement()]);

        ProceedingJoinPoint joinPoint = mockJoinPoint("AuthService.login(..)", "token");

        Object result = aspect.logSlowServiceMethods(joinPoint);

        assertThat(result).isEqualTo("token");
        assertThat(listAppender.list).isEmpty();
    }

    private ProceedingJoinPoint mockJoinPoint(String shortSignature, Object returnValue) throws Throwable {
        ProceedingJoinPoint jp = mock(ProceedingJoinPoint.class);
        Signature signature = mock(Signature.class);
        when(signature.toShortString()).thenReturn(shortSignature);
        when(jp.getSignature()).thenReturn(signature);
        when(jp.proceed()).thenReturn(returnValue);
        return jp;
    }
}
