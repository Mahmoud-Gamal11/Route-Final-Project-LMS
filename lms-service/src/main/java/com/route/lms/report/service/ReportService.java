package com.route.lms.report.service;

import com.route.lms.report.dao.CohortReportDao;
import com.route.lms.report.dto.CohortReportResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ReportService {

    private final CohortReportDao cohortReportDao;

    public ReportService(CohortReportDao cohortReportDao) {
        this.cohortReportDao = cohortReportDao;
    }

    @Transactional(readOnly = true)
    public List<CohortReportResponse> getCohortReports(int minEnrollments) {
        if (minEnrollments < 1) {
            throw new IllegalArgumentException("minEnrollments must be at least 1");
        }
        return cohortReportDao.findCohortReports(minEnrollments);
    }
}
