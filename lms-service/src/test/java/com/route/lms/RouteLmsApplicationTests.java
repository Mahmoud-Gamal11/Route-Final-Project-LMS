package com.route.lms;

import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.certificate.repository.CertificateRepository;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.progress.repository.LessonProgressRepository;
import com.route.lms.security.jwt.JwtService;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.tag.repository.TagRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class RouteLmsApplicationTests {

    @Autowired private SecurityFilterChain securityFilterChain;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;

    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private TagRepository tagRepository;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private LessonProgressRepository lessonProgressRepository;
    @Autowired private AssignmentRepository assignmentRepository;
    @Autowired private SubmissionRepository submissionRepository;
    @Autowired private CertificateRepository certificateRepository;

    @Test
    void contextAndRepositoriesLoad() {
        assertThat(securityFilterChain).isNotNull();
        assertThat(userRepository).isNotNull();
        assertThat(courseRepository).isNotNull();
        assertThat(tagRepository).isNotNull();
        assertThat(lessonRepository).isNotNull();
        assertThat(cohortRepository).isNotNull();
        assertThat(enrollmentRepository).isNotNull();
        assertThat(lessonProgressRepository).isNotNull();
        assertThat(assignmentRepository).isNotNull();
        assertThat(submissionRepository).isNotNull();
        assertThat(certificateRepository).isNotNull();
    }

    @Test
    void passwordEncoderAndJwtServiceWork() {
        String encoded = passwordEncoder.encode("Secret123");
        assertThat(passwordEncoder.matches("Secret123", encoded)).isTrue();

        User user = new User();
        user.setId(1L);
        user.setEmail("student@route.com");
        user.setRole(Role.STUDENT);

        String token = jwtService.generateAccessToken(user);
        assertThat(jwtService.validateToken(token)).isTrue();
        assertThat(jwtService.extractEmail(token)).isEqualTo("student@route.com");
    }
}
