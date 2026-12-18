package com.route.lms.enrollment.event;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
public class EnrollmentConfirmedListener {

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onEnrollmentConfirmed(EnrollmentConfirmed event) {
        log.info("Welcome {}! Your enrollment (id={}) in cohort '{}' for course '{}' is confirmed.",
                event.studentName(), event.enrollmentId(), event.cohortName(), event.courseTitle());
    }
}
