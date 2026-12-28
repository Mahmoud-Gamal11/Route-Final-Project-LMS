package com.route.lms.report.service;

import com.route.lms.report.dto.CohortReportResponse;
import com.route.lms.report.entity.CohortReportView;
import com.route.lms.report.repository.CohortReportRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ReportService {

    private final CohortReportRepository cohortReportRepository;

    public ReportService(CohortReportRepository cohortReportRepository) {
        this.cohortReportRepository = cohortReportRepository;
    }

    @Transactional(readOnly = true)
    public List<CohortReportResponse> getCohortReports(int minEnrollments) {
        if (minEnrollments < 1) {
            throw new IllegalArgumentException("minEnrollments must be at least 1");
        }
        return cohortReportRepository.findByMinEnrollments(minEnrollments).stream()
                .map(this::toResponse)
                .toList();
    }

    private CohortReportResponse toResponse(CohortReportView view) {
        return new CohortReportResponse(
                view.getCohortId(),
                view.getCourseTitle(),
                view.getCohortName(),
                view.getEnrolledCount() != null ? view.getEnrolledCount() : 0L,
                view.getPassedCount() != null ? view.getPassedCount() : 0L,
                view.getAverageFinalGrade()
        );
    }
}
