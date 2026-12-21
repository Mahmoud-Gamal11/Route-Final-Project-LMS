package com.route.notification.notification.dto;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Sealed wire contract for internal notification events sent from lms-service
 * to {@code POST /internal/notifications}.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(
                value = InternalNotificationEvent.EnrollmentConfirmedPayload.class,
                name = "ENROLLMENT_CONFIRMED"
        ),
        @JsonSubTypes.Type(
                value = InternalNotificationEvent.SubmissionGradedPayload.class,
                name = "SUBMISSION_GRADED"
        ),
        @JsonSubTypes.Type(
                value = InternalNotificationEvent.CertificateIssuedPayload.class,
                name = "CERTIFICATE_ISSUED"
        )
})
public sealed interface InternalNotificationEvent permits
        InternalNotificationEvent.EnrollmentConfirmedPayload,
        InternalNotificationEvent.SubmissionGradedPayload,
        InternalNotificationEvent.CertificateIssuedPayload {

    Long userId();

    record EnrollmentConfirmedPayload(
            @NotNull(message = "userId is required") Long userId,
            @NotBlank(message = "courseTitle is required") String courseTitle,
            @NotBlank(message = "cohortName is required") String cohortName
    ) implements InternalNotificationEvent {
    }

    record SubmissionGradedPayload(
            @NotNull(message = "userId is required") Long userId,
            @NotBlank(message = "assignmentTitle is required") String assignmentTitle,
            @NotNull(message = "finalScore is required") BigDecimal finalScore
    ) implements InternalNotificationEvent {
    }

    record CertificateIssuedPayload(
            @NotNull(message = "userId is required") Long userId,
            @NotBlank(message = "courseTitle is required") String courseTitle,
            @NotBlank(message = "verificationCode is required") String verificationCode
    ) implements InternalNotificationEvent {
    }
}
