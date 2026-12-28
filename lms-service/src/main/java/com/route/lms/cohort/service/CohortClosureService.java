package com.route.lms.cohort.service;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.certificate.entity.Certificate;
import com.route.lms.certificate.event.CertificateIssued;
import com.route.lms.certificate.repository.CertificateRepository;
import com.route.lms.certificate.service.VerificationCodeGenerator;
import com.route.lms.cohort.dto.CohortClosureResponse;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.submission.service.GradeCalculator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class CohortClosureService {

    private static final int MAX_CODE_GENERATION_ATTEMPTS = 10;

    private final CohortRepository cohortRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final AssignmentRepository assignmentRepository;
    private final SubmissionRepository submissionRepository;
    private final CertificateRepository certificateRepository;
    private final VerificationCodeGenerator codeGenerator;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final GradeCalculator gradeCalculator = new GradeCalculator();

    @Autowired
    public CohortClosureService(
            CohortRepository cohortRepository,
            EnrollmentRepository enrollmentRepository,
            AssignmentRepository assignmentRepository,
            SubmissionRepository submissionRepository,
            CertificateRepository certificateRepository,
            VerificationCodeGenerator codeGenerator,
            ApplicationEventPublisher eventPublisher,
            Clock clock) {
        this.cohortRepository = cohortRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.assignmentRepository = assignmentRepository;
        this.submissionRepository = submissionRepository;
        this.certificateRepository = certificateRepository;
        this.codeGenerator = codeGenerator;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Transactional
    public CohortClosureResponse closeCohort(Long cohortId) {
        Cohort cohort = cohortRepository.findByIdWithCourseAndInstructor(cohortId)
                .orElseThrow(() -> new ResourceNotFoundException("COHORT_NOT_FOUND", "Cohort not found"));

        if (cohort.getStatus() != CohortStatus.IN_PROGRESS) {
            throw new ConflictException(
                    "COHORT_NOT_IN_PROGRESS",
                    "Cohort must be IN_PROGRESS to be closed (current status: " + cohort.getStatus() + ")"
            );
        }

        List<Assignment> cohortAssignments = assignmentRepository.findByCohortId(cohortId);
        List<Submission> cohortSubmissions = submissionRepository.findByCohortIdWithAssignmentAndStudent(cohortId);
        List<Enrollment> activeEnrollments = enrollmentRepository.findByCohortIdAndStatusWithStudent(
                cohortId, EnrollmentStatus.ACTIVE);

        LocalDateTime issuedAt = LocalDateTime.now(clock);
        String courseTitle = cohort.getCourse().getTitle();
        int passedCount = 0;
        int failedCount = 0;
        int certificatesIssued = 0;

        for (Enrollment enrollment : activeEnrollments) {
            BigDecimal finalGrade = gradeCalculator.calculateFinalGrade(
                    enrollment.getStudent().getId(),
                    cohortAssignments,
                    cohortSubmissions
            );
            enrollment.setFinalGrade(finalGrade);

            if (finalGrade.compareTo(Certificate.PASSING_GRADE_THRESHOLD) >= 0) {
                enrollment.setStatus(EnrollmentStatus.PASSED);
                enrollmentRepository.saveAndFlush(enrollment);
                passedCount++;

                if (!certificateRepository.existsByEnrollmentId(enrollment.getId())) {
                    String verificationCode = generateUniqueVerificationCode();
                    Certificate certificate = Certificate.builder()
                            .enrollment(enrollment)
                            .verificationCode(verificationCode)
                            .finalGrade(finalGrade)
                            .issuedAt(issuedAt)
                            .build();
                    Certificate savedCertificate = certificateRepository.saveAndFlush(certificate);
                    certificatesIssued++;

                    eventPublisher.publishEvent(new CertificateIssued(
                            savedCertificate.getId(),
                            enrollment.getId(),
                            enrollment.getStudent().getId(),
                            courseTitle,
                            savedCertificate.getVerificationCode()
                    ));
                }
            } else {
                enrollment.setStatus(EnrollmentStatus.FAILED);
                enrollmentRepository.saveAndFlush(enrollment);
                failedCount++;
            }
        }

        cohort.setStatus(CohortStatus.COMPLETED);
        cohortRepository.saveAndFlush(cohort);

        return new CohortClosureResponse(
                cohort.getId(),
                cohort.getName(),
                cohort.getStatus(),
                activeEnrollments.size(),
                passedCount,
                failedCount,
                certificatesIssued
        );
    }

    private String generateUniqueVerificationCode() {
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            String candidate = codeGenerator.generate();
            if (!certificateRepository.existsByVerificationCode(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException(
                "Unable to generate a unique certificate verification code after " + MAX_CODE_GENERATION_ATTEMPTS + " attempts"
        );
    }
}
