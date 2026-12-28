package com.route.lms.enrollment.event;

import com.route.lms.notification.client.NotificationClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class EnrollmentConfirmedListener {

    private final NotificationClient notificationClient;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onEnrollmentConfirmed(EnrollmentConfirmed event) {
        log.info("Welcome {}! Your enrollment (id={}) in cohort '{}' for course '{}' is confirmed.",
                event.studentName(), event.enrollmentId(), event.cohortName(), event.courseTitle());
        try {
            notificationClient.sendEnrollmentConfirmedAsync(event);
        } catch (RuntimeException ex) {
            log.warn("Failed to schedule ENROLLMENT_CONFIRMED notification for enrollmentId={}: {}",
                    event.enrollmentId(), ex.getMessage());
        }
    }
}
