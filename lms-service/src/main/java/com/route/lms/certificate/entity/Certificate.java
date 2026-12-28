package com.route.lms.certificate.entity;

import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import jakarta.persistence.*;
import lombok.Getter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.regex.Pattern;

@Entity
@Table(name = "certificates")
@Getter
public class Certificate {

    public static final BigDecimal PASSING_GRADE_THRESHOLD = new BigDecimal("60.00");
    private static final Pattern VERIFICATION_CODE_PATTERN = Pattern.compile("^[A-Z0-9]{8}$");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "enrollment_id", nullable = false, unique = true)
    private Enrollment enrollment;

    @Column(name = "verification_code", nullable = false, unique = true, length = 16)
    private String verificationCode;

    @Column(name = "final_grade", nullable = false, precision = 5, scale = 2)
    private BigDecimal finalGrade;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private LocalDateTime issuedAt;

    protected Certificate() {
    }

    private Certificate(Builder builder) {
        this.enrollment = builder.enrollment;
        this.verificationCode = builder.verificationCode;
        this.finalGrade = builder.finalGrade.setScale(2, RoundingMode.HALF_UP);
        this.issuedAt = builder.issuedAt;
    }

    public static Builder builder() {
        return new Builder();
    }

    @PrePersist
    protected void onCreate() {
        if (this.issuedAt == null) {
            this.issuedAt = LocalDateTime.now();
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Certificate other)) return false;
        return id != null && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    @Override
    public String toString() {
        return "Certificate{id=" + id + ", verificationCode='" + verificationCode + "', finalGrade=" + finalGrade + "}";
    }

    public static final class Builder {

        private Enrollment enrollment;
        private String verificationCode;
        private BigDecimal finalGrade;
        private LocalDateTime issuedAt;

        private Builder() {
        }

        public Builder enrollment(Enrollment enrollment) {
            this.enrollment = enrollment;
            return this;
        }

        public Builder verificationCode(String verificationCode) {
            this.verificationCode = verificationCode;
            return this;
        }

        public Builder finalGrade(BigDecimal finalGrade) {
            this.finalGrade = finalGrade;
            return this;
        }

        public Builder issuedAt(LocalDateTime issuedAt) {
            this.issuedAt = issuedAt;
            return this;
        }

        public Certificate build() {
            if (enrollment == null) {
                throw new IllegalArgumentException("Certificate enrollment must not be null");
            }
            if (enrollment.getStatus() != EnrollmentStatus.PASSED) {
                throw new IllegalArgumentException("Certificate can only be issued for a PASSED enrollment");
            }
            if (verificationCode == null || !VERIFICATION_CODE_PATTERN.matcher(verificationCode).matches()) {
                throw new IllegalArgumentException("Certificate verificationCode must match ^[A-Z0-9]{8}$");
            }
            if (finalGrade == null || finalGrade.compareTo(PASSING_GRADE_THRESHOLD) < 0) {
                throw new IllegalArgumentException("Certificate finalGrade must be at least 60.00");
            }
            if (issuedAt == null) {
                throw new IllegalArgumentException("Certificate issuedAt must not be null");
            }
            return new Certificate(this);
        }
    }
}
