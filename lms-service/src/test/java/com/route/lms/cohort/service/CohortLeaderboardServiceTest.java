package com.route.lms.cohort.service;

import com.route.lms.cohort.dto.LeaderboardEntryResponse;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.course.entity.Course;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortLeaderboardServiceTest {

    @Mock private CohortRepository cohortRepository;
    @Mock private EnrollmentRepository enrollmentRepository;
    @Mock private UserRepository userRepository;

    private CohortLeaderboardService leaderboardService;
    private User instructor;
    private User cohortStudent;
    private User outsiderStudent;
    private Cohort cohort;

    @BeforeEach
    void setUp() {
        leaderboardService = new CohortLeaderboardService(cohortRepository, enrollmentRepository, userRepository);

        instructor = user(10L, "inst@route.com", "Dr. Instructor", Role.INSTRUCTOR);
        cohortStudent = user(20L, "stud@route.com", "Ali", Role.STUDENT);
        outsiderStudent = user(99L, "outsider@route.com", "Outsider", Role.STUDENT);

        Course course = new Course();
        course.setId(5L);
        course.setInstructor(instructor);

        cohort = new Cohort();
        cohort.setId(100L);
        cohort.setCourse(course);
    }

    @Test
    void sortsInJavaByFinalGradeDescThenFullNameAscAndCapsAtTopTen() {
        List<Enrollment> unsorted = new ArrayList<>();
        // 12 students with ties
        unsorted.add(gradedEnrollment(1L, "Ziad", "90.00"));
        unsorted.add(gradedEnrollment(2L, "Ahmed", "90.00"));
        unsorted.add(gradedEnrollment(3L, "Mona", "95.00"));
        for (int i = 4; i <= 12; i++) {
            unsorted.add(gradedEnrollment((long) i, "Student " + i, String.valueOf(50 + i)));
        }

        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("inst@route.com")).thenReturn(Optional.of(instructor));
        when(enrollmentRepository.findByCohortIdWithFinalGradeAndStudent(100L)).thenReturn(unsorted);

        List<LeaderboardEntryResponse> board = leaderboardService.getLeaderboard(100L, "inst@route.com");

        assertThat(board).hasSize(10);
        assertThat(board.get(0).rank()).isEqualTo(1);
        assertThat(board.get(0).studentName()).isEqualTo("Mona");
        assertThat(board.get(0).finalGrade()).isEqualByComparingTo("95.00");

        // Tie on 90.00 -> Ahmed before Ziad
        assertThat(board.get(1).rank()).isEqualTo(2);
        assertThat(board.get(1).studentName()).isEqualTo("Ahmed");
        assertThat(board.get(2).rank()).isEqualTo(3);
        assertThat(board.get(2).studentName()).isEqualTo("Ziad");
    }

    @Test
    void enrolledStudentCanAccessLeaderboardWhileUnrelatedStudentReceives403() {
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("stud@route.com")).thenReturn(Optional.of(cohortStudent));
        when(enrollmentRepository.existsByStudentIdAndCohortId(20L, 100L)).thenReturn(true);
        when(enrollmentRepository.findByCohortIdWithFinalGradeAndStudent(100L)).thenReturn(List.of());

        assertThat(leaderboardService.getLeaderboard(100L, "stud@route.com")).isEmpty();

        when(userRepository.findByEmail("outsider@route.com")).thenReturn(Optional.of(outsiderStudent));
        when(enrollmentRepository.existsByStudentIdAndCohortId(99L, 100L)).thenReturn(false);

        assertThatThrownBy(() -> leaderboardService.getLeaderboard(100L, "outsider@route.com"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void missingCohortThrows404() {
        when(cohortRepository.findByIdWithCourseAndInstructor(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> leaderboardService.getLeaderboard(404L, "inst@route.com"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private Enrollment gradedEnrollment(Long id, String name, String grade) {
        Enrollment e = new Enrollment();
        e.setId(id);
        e.setStudent(user(id + 100, "s" + id + "@route.com", name, Role.STUDENT));
        e.setCohort(cohort);
        e.setFinalGrade(new BigDecimal(grade));
        e.setStatus(new BigDecimal(grade).compareTo(new BigDecimal("60.00")) >= 0
                ? EnrollmentStatus.PASSED : EnrollmentStatus.FAILED);
        return e;
    }

    private static User user(Long id, String email, String fullName, Role role) {
        User u = new User();
        u.setId(id);
        u.setEmail(email);
        u.setFullName(fullName);
        u.setRole(role);
        return u;
    }
}
