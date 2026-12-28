package com.route.lms.certificate.service;

import com.route.lms.certificate.dto.CertificateVerificationResponse;
import com.route.lms.certificate.entity.Certificate;
import com.route.lms.certificate.repository.CertificateRepository;
import com.route.lms.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CertificateService {

    private final CertificateRepository certificateRepository;

    public CertificateService(CertificateRepository certificateRepository) {
        this.certificateRepository = certificateRepository;
    }

    @Transactional(readOnly = true)
    public CertificateVerificationResponse verifyCertificate(String code) {
        Certificate certificate = certificateRepository.findByVerificationCodeWithDetails(code)
                .orElseThrow(() -> new ResourceNotFoundException("CERTIFICATE_NOT_FOUND", "Certificate not found"));

        return new CertificateVerificationResponse(
                certificate.getEnrollment().getStudent().getFullName(),
                certificate.getEnrollment().getCohort().getCourse().getTitle(),
                certificate.getFinalGrade(),
                certificate.getIssuedAt()
        );
    }
}
