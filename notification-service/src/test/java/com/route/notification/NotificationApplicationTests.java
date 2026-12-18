package com.route.notification;

import com.route.notification.notification.entity.Notification;
import com.route.notification.notification.entity.NotificationType;
import com.route.notification.notification.repository.NotificationRepository;
import com.route.notification.notification.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class NotificationApplicationTests {

    @Autowired private SecurityFilterChain securityFilterChain;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private NotificationService notificationService;

    @Test
    void contextLoadsAndRepositoryPersistsNotification() {
        assertThat(securityFilterChain).isNotNull();

        Notification notification = new Notification();
        notification.setUserId(42L);
        notification.setType(NotificationType.ENROLLMENT_CONFIRMED);
        notification.setTitle("Enrolled");
        notification.setMessage("Welcome to Java Spring Boot Cohort 1");

        Notification saved = notificationRepository.save(notification);
        assertThat(saved.getId()).isNotNull();
        assertThat(notificationService.getUnreadCount(42L).unreadCount()).isEqualTo(1L);
    }
}
