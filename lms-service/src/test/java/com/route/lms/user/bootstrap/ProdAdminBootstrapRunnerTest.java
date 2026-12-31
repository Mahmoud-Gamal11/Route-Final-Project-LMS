package com.route.lms.user.bootstrap;

import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ProdAdminBootstrapRunnerTest {

    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
    }

    @Test
    void createsAdminWithBcryptPasswordWhenBothVarsConfiguredAndNoAdminExists() {
        ProdAdminBootstrapRunner runner = new ProdAdminBootstrapRunner(
                userRepository, passwordEncoder, "Admin@Route.com", "StrongProdPass!123"
        );

        runner.run(new DefaultApplicationArguments());

        User saved = userRepository.findByEmail("admin@route.com").orElseThrow();
        assertThat(saved.getRole()).isEqualTo(Role.ADMIN);
        assertThat(saved.getPassword()).isNotEqualTo("StrongProdPass!123");
        assertThat(passwordEncoder.matches("StrongProdPass!123", saved.getPassword())).isTrue();
    }

    @Test
    void skipsCreationWhenAdminAlreadyExists() {
        User existingAdmin = new User();
        existingAdmin.setFullName("Existing Admin");
        existingAdmin.setEmail("existing-admin@route.com");
        existingAdmin.setPassword(passwordEncoder.encode("ExistingPass123"));
        existingAdmin.setRole(Role.ADMIN);
        userRepository.saveAndFlush(existingAdmin);

        ProdAdminBootstrapRunner runner = new ProdAdminBootstrapRunner(
                userRepository, passwordEncoder, "new-admin@route.com", "StrongProdPass!123"
        );

        runner.run(new DefaultApplicationArguments());

        assertThat(userRepository.count()).isEqualTo(1);
        assertThat(userRepository.findByEmail("new-admin@route.com")).isEmpty();
    }

    @Test
    void skipsCreationWhenEmailIsMissing() {
        ProdAdminBootstrapRunner runner = new ProdAdminBootstrapRunner(
                userRepository, passwordEncoder, "   ", "StrongProdPass!123"
        );

        runner.run(new DefaultApplicationArguments());

        assertThat(userRepository.count()).isZero();
    }

    @Test
    void skipsCreationWhenPasswordIsMissing() {
        ProdAdminBootstrapRunner runner = new ProdAdminBootstrapRunner(
                userRepository, passwordEncoder, "admin@route.com", ""
        );

        runner.run(new DefaultApplicationArguments());

        assertThat(userRepository.count()).isZero();
    }

    @Test
    void restartDoesNotCreateDuplicateAdmins() {
        ProdAdminBootstrapRunner runner = new ProdAdminBootstrapRunner(
                userRepository, passwordEncoder, "admin@route.com", "StrongProdPass!123"
        );

        runner.run(new DefaultApplicationArguments());
        runner.run(new DefaultApplicationArguments());

        assertThat(userRepository.count()).isEqualTo(1);
    }

    @Test
    void doesNotSilentlyPromoteExistingNonAdminAccount() {
        User student = new User();
        student.setFullName("Regular Student");
        student.setEmail("admin@route.com");
        student.setPassword(passwordEncoder.encode("StudentPass123"));
        student.setRole(Role.STUDENT);
        userRepository.saveAndFlush(student);

        ProdAdminBootstrapRunner runner = new ProdAdminBootstrapRunner(
                userRepository, passwordEncoder, "admin@route.com", "StrongProdPass!123"
        );

        runner.run(new DefaultApplicationArguments());

        User reloaded = userRepository.findByEmail("admin@route.com").orElseThrow();
        assertThat(reloaded.getRole()).isEqualTo(Role.STUDENT);
    }
}
