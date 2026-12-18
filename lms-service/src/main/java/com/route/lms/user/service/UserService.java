package com.route.lms.user.service;

import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.user.dto.CreateInstructorRequest;
import com.route.lms.user.dto.UserResponse;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.mapper.UserMapper;
import com.route.lms.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper userMapper;

    @Transactional(readOnly = true)
    public UserResponse getCurrentUserProfile(String email) {
        String normalizedEmail = normalizeEmail(email);
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return userMapper.toResponse(user);
    }

    @Transactional
    public UserResponse createInstructor(CreateInstructorRequest request) {
        return createUser(
                request.fullName(),
                request.email(),
                request.password(),
                request.phone(),
                Role.INSTRUCTOR
        );
    }

    @Transactional
    public UserResponse createUser(String fullName, String email, String rawPassword, String phone, Role role) {
        String normalizedEmail = normalizeEmail(email);
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ConflictException("EMAIL_ALREADY_EXISTS", "Email is already registered");
        }

        User user = new User();
        user.setFullName(fullName.trim());
        user.setEmail(normalizedEmail);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setPhone(phone != null && !phone.isBlank() ? phone.trim() : null);
        user.setRole(role);

        User saved = userRepository.save(user);
        log.info("Created user id={} with role={}", saved.getId(), saved.getRole());
        return userMapper.toResponse(saved);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
