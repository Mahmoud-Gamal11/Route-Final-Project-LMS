package com.route.lms.certificate.entity;

import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CertificateBuilderTest {

    private static final LocalDateTime ISSUED_AT = LocalDateTime.of(2027, 4, 1, 12, 0);
    private Enrollment passedEnrollment;

    @BeforeEach
    void setUp() {
        passedEnrollment = new Enrollment();
        passedEnrollment.setId(10L);
        passedEnrollment.setStatus(EnrollmentStatus.PASSED);
    }

    @Test
    void builderCreatesValidImmutableCertificate() {
        Certificate cert = Certificate.builder()
                .enrollment(passedEnrollment)
                .verificationCode("AB12CD34")
                .finalGrade(new BigDecimal("85.50"))
                .issuedAt(ISSUED_AT)
                .build();

        assertThat(cert.getEnrollment()).isSameAs(passedEnrollment);
        assertThat(cert.getVerificationCode()).isEqualTo("AB12CD34");
        assertThat(cert.getFinalGrade()).isEqualByComparingTo("85.50");
        assertThat(cert.getIssuedAt()).isEqualTo(ISSUED_AT);
    }

    @Test
    void builderRejectsMissingOrNonPassedEnrollment() {
        assertThatThrownBy(() -> Certificate.builder()
                .verificationCode("AB12CD34")
                .finalGrade(new BigDecimal("70.00"))
                .issuedAt(ISSUED_AT)
                .build())
                .isInstanceOf(IllegalArgumentException.class);

        Enrollment failed = new Enrollment();
        failed.setId(11L);
        failed.setStatus(EnrollmentStatus.FAILED);
        assertThatThrownBy(() -> Certificate.builder()
                .enrollment(failed)
                .verificationCode("AB12CD34")
                .finalGrade(new BigDecimal("70.00"))
                .issuedAt(ISSUED_AT)
                .build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void builderRejectsMissingOrInvalidVerificationCode() {
        for (String invalidCode : new String[]{null, "", "SHORT", "ab12cd34", "AB12-D34", "TOOLONG12"}) {
            assertThatThrownBy(() -> Certificate.builder()
                    .enrollment(passedEnrollment)
                    .verificationCode(invalidCode)
                    .finalGrade(new BigDecimal("75.00"))
                    .issuedAt(ISSUED_AT)
                    .build())
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void builderRejectsNullOrBelowSixtyFinalGradeAndMissingIssuedAt() {
        assertThatThrownBy(() -> Certificate.builder()
                .enrollment(passedEnrollment)
                .verificationCode("AB12CD34")
                .finalGrade(null)
                .issuedAt(ISSUED_AT)
                .build())
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> Certificate.builder()
                .enrollment(passedEnrollment)
                .verificationCode("AB12CD34")
                .finalGrade(new BigDecimal("59.99"))
                .issuedAt(ISSUED_AT)
                .build())
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> Certificate.builder()
                .enrollment(passedEnrollment)
                .verificationCode("AB12CD34")
                .finalGrade(new BigDecimal("60.00"))
                .issuedAt(null)
                .build())
                .isInstanceOf(IllegalArgumentException.class);
    }
}
