package com.route.notification.notification.service;

import com.route.notification.common.exception.ResourceNotFoundException;
import com.route.notification.notification.dto.InternalNotificationEvent;
import com.route.notification.notification.dto.NotificationResponse;
import com.route.notification.notification.dto.UnreadCountResponse;
import com.route.notification.notification.entity.Notification;
import com.route.notification.notification.entity.NotificationType;
import com.route.notification.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;

    @Transactional(readOnly = true)
    public Page<NotificationResponse> getUserNotifications(Long userId, boolean unreadOnly, int page, int size) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50));
        Page<Notification> notifications = unreadOnly
                ? notificationRepository.findByUserIdAndReadFalseOrderByCreatedAtDesc(userId, pageable)
                : notificationRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
        return notifications.map(NotificationResponse::from);
    }

    @Transactional(readOnly = true)
    public UnreadCountResponse getUnreadCount(Long userId) {
        return new UnreadCountResponse(notificationRepository.countByUserIdAndReadFalse(userId));
    }

    @Transactional
    public NotificationResponse markAsRead(Long id, Long userId) {
        Notification notification = notificationRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));
        if (!Boolean.TRUE.equals(notification.getRead())) {
            notification.setRead(true);
            notification = notificationRepository.save(notification);
        }
        return NotificationResponse.from(notification);
    }

    @Transactional
    public NotificationResponse createFromEvent(InternalNotificationEvent event) {
        Notification notification = new Notification();
        notification.setUserId(event.userId());
        notification.setRead(false);

        switch (event) {
            case InternalNotificationEvent.EnrollmentConfirmedPayload e -> {
                notification.setType(NotificationType.ENROLLMENT_CONFIRMED);
                notification.setTitle("Enrollment Confirmed");
                notification.setMessage(truncate(
                        "You have been enrolled in '" + e.courseTitle() + "' (" + e.cohortName() + ").", 500
                ));
            }
            case InternalNotificationEvent.SubmissionGradedPayload s -> {
                notification.setType(NotificationType.SUBMISSION_GRADED);
                notification.setTitle("Submission Graded");
                notification.setMessage(truncate(
                        "Your submission for '" + s.assignmentTitle() + "' has been graded. Final score: "
                                + s.finalScore().setScale(2, RoundingMode.HALF_UP) + ".", 500
                ));
            }
            case InternalNotificationEvent.CertificateIssuedPayload c -> {
                notification.setType(NotificationType.CERTIFICATE_ISSUED);
                notification.setTitle("Certificate Issued");
                notification.setMessage(truncate(
                        "Your certificate for '" + c.courseTitle()
                                + "' has been issued. Verification code: " + c.verificationCode() + ".", 500
                ));
            }
        }

        Notification saved = notificationRepository.save(notification);
        return NotificationResponse.from(saved);
    }

    private String truncate(String value, int maxLen) {
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}
