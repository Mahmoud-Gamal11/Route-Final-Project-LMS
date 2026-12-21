package com.route.lms.assignment.service;

import com.route.lms.assignment.dto.AssignmentResponse;
import com.route.lms.assignment.dto.CreateAssignmentRequest;
import com.route.lms.assignment.entity.Assignment;
import com.route.lms.assignment.entity.LatePolicy;
import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.course.entity.Course;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AssignmentServiceTest {

    private static final LocalDateTime DUE_AT = LocalDateTime.of(2027, 2, 15, 23, 59);

    @Mock
    private AssignmentRepository assignmentRepository;

    @Mock
    private CohortRepository cohortRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private AssignmentService assignmentService;

    private User ownerInstructor;
    private User otherInstructor;
    private User studentUser;
    private User adminUser;
    private Cohort cohort;

    @BeforeEach
    void setUp() {
        ownerInstructor = user(10L, "owner@route.com", Role.INSTRUCTOR);
        otherInstructor = user(11L, "other@route.com", Role.INSTRUCTOR);
        studentUser = user(20L, "student@route.com", Role.STUDENT);
        adminUser = user(1L, "admin@route.com", Role.ADMIN);

        Course course = new Course();
        course.setId(5L);
        course.setTitle("Spring Boot Mastery");
        course.setInstructor(ownerInstructor);

        cohort = new Cohort();
        cohort.setId(100L);
        cohort.setName("Spring Boot - Feb 2027");
        cohort.setCourse(course);
    }

    @Test
    void createAssignmentByOwningInstructorPersistsAllFieldsAndReturnsResponse() {
        CreateAssignmentRequest request = new CreateAssignmentRequest(
                "  Spring Boot Assignment 1  ",
                "  Build a REST API using Spring Boot.  ",
                100L,
                DUE_AT,
                LatePolicy.FIXED_PENALTY,
                10
        );

        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("owner@route.com")).thenReturn(Optional.of(ownerInstructor));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment saved = inv.getArgument(0);
            saved.setId(55L);
            return saved;
        });

        AssignmentResponse response = assignmentService.createAssignment(100L, request, "owner@route.com");

        ArgumentCaptor<Assignment> captor = ArgumentCaptor.forClass(Assignment.class);
        verify(assignmentRepository).save(captor.capture());

        Assignment persisted = captor.getValue();
        assertThat(persisted.getCohort()).isSameAs(cohort);
        assertThat(persisted.getTitle()).isEqualTo("Spring Boot Assignment 1");
        assertThat(persisted.getDescription()).isEqualTo("Build a REST API using Spring Boot.");
        assertThat(persisted.getMaxScore()).isEqualTo(100L);
        assertThat(persisted.getDueAt()).isEqualTo(DUE_AT);
        assertThat(persisted.getLatePolicy()).isEqualTo(LatePolicy.FIXED_PENALTY);
        assertThat(persisted.getPenaltyPercent()).isEqualTo(10);

        assertThat(response.id()).isEqualTo(55L);
        assertThat(response.cohortId()).isEqualTo(100L);
        assertThat(response.title()).isEqualTo("Spring Boot Assignment 1");
        assertThat(response.description()).isEqualTo("Build a REST API using Spring Boot.");
        assertThat(response.maxScore()).isEqualTo(100L);
        assertThat(response.dueAt()).isEqualTo(DUE_AT);
        assertThat(response.latePolicy()).isEqualTo(LatePolicy.FIXED_PENALTY);
        assertThat(response.penaltyPercent()).isEqualTo(10);
    }

    @Test
    void createAssignmentWithMissingCohortThrowsResourceNotFoundException() {
        CreateAssignmentRequest request = validFixedPenaltyRequest(10);
        when(cohortRepository.findByIdWithCourseAndInstructor(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> assignmentService.createAssignment(999L, request, "owner@route.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Cohort not found");

        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void createAssignmentByDifferentInstructorThrowsAccessDeniedException() {
        CreateAssignmentRequest request = validFixedPenaltyRequest(10);
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("other@route.com")).thenReturn(Optional.of(otherInstructor));

        assertThatThrownBy(() -> assignmentService.createAssignment(100L, request, "other@route.com"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void createAssignmentByStudentThrowsAccessDeniedException() {
        CreateAssignmentRequest request = validFixedPenaltyRequest(10);
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(studentUser));

        assertThatThrownBy(() -> assignmentService.createAssignment(100L, request, "student@route.com"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void createAssignmentByAdminThrowsAccessDeniedException() {
        CreateAssignmentRequest request = validFixedPenaltyRequest(10);
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("admin@route.com")).thenReturn(Optional.of(adminUser));

        assertThatThrownBy(() -> assignmentService.createAssignment(100L, request, "admin@route.com"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void rejectLateWithNullPenaltyPercentIsAccepted() {
        CreateAssignmentRequest request = new CreateAssignmentRequest(
                "JWT Assignment",
                "Implement JWT auth",
                50L,
                DUE_AT,
                LatePolicy.REJECT_LATE,
                null
        );

        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("owner@route.com")).thenReturn(Optional.of(ownerInstructor));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment saved = inv.getArgument(0);
            saved.setId(56L);
            return saved;
        });

        AssignmentResponse response = assignmentService.createAssignment(100L, request, "owner@route.com");

        assertThat(response.id()).isEqualTo(56L);
        assertThat(response.latePolicy()).isEqualTo(LatePolicy.REJECT_LATE);
        assertThat(response.penaltyPercent()).isNull();
    }

    @Test
    void fixedPenaltyWithZeroPercentIsAccepted() {
        CreateAssignmentRequest request = validFixedPenaltyRequest(0);
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("owner@route.com")).thenReturn(Optional.of(ownerInstructor));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment saved = inv.getArgument(0);
            saved.setId(57L);
            return saved;
        });

        AssignmentResponse response = assignmentService.createAssignment(100L, request, "owner@route.com");

        assertThat(response.penaltyPercent()).isEqualTo(0);
    }

    @Test
    void fixedPenaltyWithFiftyPercentIsAccepted() {
        CreateAssignmentRequest request = validFixedPenaltyRequest(50);
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("owner@route.com")).thenReturn(Optional.of(ownerInstructor));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment saved = inv.getArgument(0);
            saved.setId(58L);
            return saved;
        });

        AssignmentResponse response = assignmentService.createAssignment(100L, request, "owner@route.com");

        assertThat(response.penaltyPercent()).isEqualTo(50);
    }

    @Test
    void fixedPenaltyWithMissingPenaltyPercentIsRejected() {
        CreateAssignmentRequest request = validFixedPenaltyRequest(null);
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("owner@route.com")).thenReturn(Optional.of(ownerInstructor));

        assertThatThrownBy(() -> assignmentService.createAssignment(100L, request, "owner@route.com"))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void fixedPenaltyOutsideZeroToFiftyRangeIsRejected() {
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("owner@route.com")).thenReturn(Optional.of(ownerInstructor));

        assertThatThrownBy(() -> assignmentService.createAssignment(100L, validFixedPenaltyRequest(-1), "owner@route.com"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> assignmentService.createAssignment(100L, validFixedPenaltyRequest(51), "owner@route.com"))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(assignmentRepository);
    }

    @Test
    void rejectLateWithNonNullPenaltyPercentIsRejected() {
        CreateAssignmentRequest request = new CreateAssignmentRequest(
                "JWT Assignment",
                "Implement JWT auth",
                50L,
                DUE_AT,
                LatePolicy.REJECT_LATE,
                10
        );
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("owner@route.com")).thenReturn(Optional.of(ownerInstructor));

        assertThatThrownBy(() -> assignmentService.createAssignment(100L, request, "owner@route.com"))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(assignmentRepository);
    }

    @ParameterizedTest
    @ValueSource(longs = {1L, 999L, 1000L, 2_147_483_647L, 2_147_483_648L, 9_999_999_998L, 9_999_999_999L})
    void validNumber10MaxScoreBoundariesAreAccepted(long maxScore) {
        CreateAssignmentRequest request = new CreateAssignmentRequest(
                "Boundary Assignment",
                "Testing maxScore=" + maxScore,
                maxScore,
                DUE_AT,
                LatePolicy.REJECT_LATE,
                null
        );
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("owner@route.com")).thenReturn(Optional.of(ownerInstructor));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment saved = inv.getArgument(0);
            saved.setId(70L);
            return saved;
        });

        AssignmentResponse response = assignmentService.createAssignment(100L, request, "owner@route.com");

        assertThat(response.maxScore()).isEqualTo(maxScore);
    }

    @Test
    void nonPositiveOrNullMaxScoreIsRejected() {
        when(cohortRepository.findByIdWithCourseAndInstructor(100L)).thenReturn(Optional.of(cohort));
        when(userRepository.findByEmail("owner@route.com")).thenReturn(Optional.of(ownerInstructor));

        for (Long invalidMaxScore : new Long[]{0L, -1L, null, 10_000_000_000L}) {
            CreateAssignmentRequest request = new CreateAssignmentRequest(
                    "Invalid MaxScore",
                    "Description",
                    invalidMaxScore,
                    DUE_AT,
                    LatePolicy.REJECT_LATE,
                    null
            );
            assertThatThrownBy(() -> assignmentService.createAssignment(100L, request, "owner@route.com"))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        verifyNoInteractions(assignmentRepository);
    }

    private static CreateAssignmentRequest validFixedPenaltyRequest(Integer penaltyPercent) {
        return new CreateAssignmentRequest(
                "Spring Boot Assignment 1",
                "Build a REST API using Spring Boot.",
                100L,
                DUE_AT,
                LatePolicy.FIXED_PENALTY,
                penaltyPercent
        );
    }

    private static User user(Long id, String email, Role role) {
        User u = new User();
        u.setId(id);
        u.setEmail(email);
        u.setRole(role);
        return u;
    }
}
