package com.route.lms.user.bootstrap;

import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * Safely provisions an initial ADMIN account in the {@code prod} profile when
 * {@code ADMIN_EMAIL} and {@code ADMIN_PASSWORD} are both configured and no ADMIN exists.
 */
@Slf4j
@Component
@Profile("prod")
public class ProdAdminBootstrapRunner implements ApplicationRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminEmail;
    private final String adminPassword;

    public ProdAdminBootstrapRunner(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.bootstrap.admin.email:}") String adminEmail,
            @Value("${app.bootstrap.admin.password:}") String adminPassword
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (adminEmail == null || adminEmail.isBlank() || adminPassword == null || adminPassword.isBlank()) {
            log.info("Production admin bootstrap skipped: ADMIN_EMAIL or ADMIN_PASSWORD not configured");
            return;
        }

        if (userRepository.existsByRole(Role.ADMIN)) {
            log.info("Production admin bootstrap skipped: an ADMIN account already exists");
            return;
        }

        String normalizedEmail = adminEmail.trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmail(normalizedEmail)) {
            log.warn("Production admin bootstrap skipped: configured email already exists; refusing silent promotion");
            return;
        }

        User admin = new User();
        admin.setFullName("System Administrator");
        admin.setEmail(normalizedEmail);
        admin.setPassword(passwordEncoder.encode(adminPassword));
        admin.setRole(Role.ADMIN);

        User saved = userRepository.save(admin);
        log.info("Provisioned initial ADMIN account id={}", saved.getId());
    }
}
