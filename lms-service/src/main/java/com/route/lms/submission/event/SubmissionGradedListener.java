package com.route.lms.submission.event;

import com.route.lms.notification.client.NotificationClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class SubmissionGradedListener {

    private final NotificationClient notificationClient;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSubmissionGraded(SubmissionGraded event) {
        try {
            notificationClient.sendSubmissionGradedAsync(event);
        } catch (RuntimeException ex) {
            log.warn("Failed to schedule SUBMISSION_GRADED notification for submissionId={}: {}",
                    event.submissionId(), ex.getMessage());
        }
    }
}
