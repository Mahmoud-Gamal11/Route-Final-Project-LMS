package com.route.lms.common.aspect;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.function.LongSupplier;

@Slf4j
@Aspect
@Component
public class SlowServiceMethodAspect {

    public static final long SLOW_THRESHOLD_MS = 500L;

    private final LongSupplier nanoTimeSupplier;

    @Autowired
    public SlowServiceMethodAspect() {
        this(System::nanoTime);
    }

    SlowServiceMethodAspect(LongSupplier nanoTimeSupplier) {
        this.nanoTimeSupplier = nanoTimeSupplier;
    }

    @Around("execution(* com.route.lms..service..*(..))")
    public Object logSlowServiceMethods(ProceedingJoinPoint joinPoint) throws Throwable {
        long startNanos = nanoTimeSupplier.getAsLong();
        try {
            return joinPoint.proceed();
        } finally {
            long durationMs = (nanoTimeSupplier.getAsLong() - startNanos) / 1_000_000L;
            if (durationMs > SLOW_THRESHOLD_MS) {
                log.warn("Slow service method: {} took {} ms",
                        joinPoint.getSignature().toShortString(), durationMs);
            }
        }
    }
}
