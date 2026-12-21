package com.route.notification.notification.controller;

import com.route.notification.notification.dto.InternalNotificationEvent;
import com.route.notification.notification.dto.NotificationResponse;
import com.route.notification.notification.service.NotificationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/notifications")
@RequiredArgsConstructor
public class InternalNotificationController {

    private final NotificationService notificationService;

    @PostMapping
    public ResponseEntity<NotificationResponse> receiveNotification(
            @Valid @RequestBody InternalNotificationEvent event
    ) {
        NotificationResponse created = notificationService.createFromEvent(event);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
