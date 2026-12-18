package com.route.lms.enrollment.event;

public record EnrollmentConfirmed(
        Long enrollmentId,
        Long studentId,
        String studentName,
        String studentEmail,
        Long cohortId,
        String cohortName,
        String courseTitle
) {
}
