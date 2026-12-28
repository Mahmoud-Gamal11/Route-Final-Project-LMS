package com.route.lms.certificate.repository;

import com.route.lms.certificate.entity.Certificate;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CertificateRepository extends JpaRepository<Certificate, Long> {

    Optional<Certificate> findByVerificationCode(String verificationCode);

    @EntityGraph(attributePaths = {
            "enrollment",
            "enrollment.student",
            "enrollment.cohort",
            "enrollment.cohort.course"
    })
    @Query("SELECT c FROM Certificate c WHERE c.verificationCode = :code")
    Optional<Certificate> findByVerificationCodeWithDetails(@Param("code") String code);

    boolean existsByVerificationCode(String verificationCode);

    boolean existsByEnrollmentId(Long enrollmentId);
}
