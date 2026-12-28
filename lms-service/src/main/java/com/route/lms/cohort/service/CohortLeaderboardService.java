package com.route.lms.cohort.service;

import com.route.lms.cohort.dto.LeaderboardEntryResponse;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class CohortLeaderboardService {

    private static final int LEADERBOARD_LIMIT = 10;

    private static final Comparator<Enrollment> LEADERBOARD_COMPARATOR = Comparator
            .comparing(Enrollment::getFinalGrade, Comparator.reverseOrder())
            .thenComparing(e -> e.getStudent().getFullName(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(e -> e.getStudent().getFullName());

    private final CohortRepository cohortRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;

    public CohortLeaderboardService(
            CohortRepository cohortRepository,
            EnrollmentRepository enrollmentRepository,
            UserRepository userRepository) {
        this.cohortRepository = cohortRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<LeaderboardEntryResponse> getLeaderboard(Long cohortId, String userEmail) {
        Cohort cohort = cohortRepository.findByIdWithCourseAndInstructor(cohortId)
                .orElseThrow(() -> new ResourceNotFoundException("COHORT_NOT_FOUND", "Cohort not found"));

        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("USER_NOT_FOUND", "User not found"));

        if (!canAccessLeaderboard(cohort, user)) {
            throw new AccessDeniedException("Only cohort students and the course instructor can view the leaderboard");
        }

        List<Enrollment> gradedEnrollments = enrollmentRepository.findByCohortIdWithFinalGradeAndStudent(cohortId);

        List<Enrollment> topEnrollments = gradedEnrollments.stream()
                .filter(e -> e.getFinalGrade() != null)
                .sorted(LEADERBOARD_COMPARATOR)
                .limit(LEADERBOARD_LIMIT)
                .toList();

        List<LeaderboardEntryResponse> result = new ArrayList<>(topEnrollments.size());
        for (int i = 0; i < topEnrollments.size(); i++) {
            Enrollment e = topEnrollments.get(i);
            result.add(new LeaderboardEntryResponse(
                    i + 1,
                    e.getStudent().getId(),
                    e.getStudent().getFullName(),
                    e.getFinalGrade(),
                    e.getStatus()
            ));
        }
        return result;
    }

    private boolean canAccessLeaderboard(Cohort cohort, User user) {
        if (user.getRole() == Role.INSTRUCTOR) {
            return cohort.getCourse() != null
                    && cohort.getCourse().getInstructor() != null
                    && cohort.getCourse().getInstructor().getId().equals(user.getId());
        }
        if (user.getRole() == Role.STUDENT) {
            return enrollmentRepository.existsByStudentIdAndCohortId(user.getId(), cohort.getId());
        }
        return false;
    }
}
