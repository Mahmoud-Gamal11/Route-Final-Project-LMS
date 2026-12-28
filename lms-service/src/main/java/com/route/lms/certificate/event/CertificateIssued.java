package com.route.lms.certificate.event;

public record CertificateIssued(
        Long certificateId,
        Long enrollmentId,
        Long studentId,
        String courseTitle,
        String verificationCode
) {
}
