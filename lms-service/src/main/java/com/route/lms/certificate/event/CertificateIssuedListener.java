package com.route.lms.certificate.event;

import com.route.lms.notification.client.NotificationClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class CertificateIssuedListener {

    private final NotificationClient notificationClient;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCertificateIssued(CertificateIssued event) {
        try {
            notificationClient.sendCertificateIssuedAsync(event);
        } catch (RuntimeException ex) {
            log.warn("Failed to schedule CERTIFICATE_ISSUED notification for certificateId={}: {}",
                    event.certificateId(), ex.getMessage());
        }
    }
}
