package com.route.lms.certificate.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CertificateVerificationResponse(
        String studentName,
        String courseTitle,
        BigDecimal finalGrade,
        LocalDateTime issuedAt
) {
}
