package com.route.lms.auth.service;

import com.route.lms.auth.dto.LoginRequest;
import com.route.lms.auth.dto.LoginResponse;
import com.route.lms.auth.dto.RegisterRequest;
import com.route.lms.common.exception.TooManyRequestsException;
import com.route.lms.common.exception.UnauthorizedException;
import com.route.lms.security.config.JwtProperties;
import com.route.lms.security.jwt.JwtService;
import com.route.lms.security.service.LoginAttemptService;
import com.route.lms.user.dto.UserResponse;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.mapper.UserMapper;
import com.route.lms.user.repository.UserRepository;
import com.route.lms.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String INVALID_CREDENTIALS_MESSAGE = "Invalid email or password";

    private final UserService userService;
    private final UserRepository userRepository;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final LoginAttemptService loginAttemptService;
    private final UserMapper userMapper;

    @Transactional
    public UserResponse register(RegisterRequest request) {
        return userService.createUser(
                request.fullName(),
                request.email(),
                request.password(),
                request.phone(),
                Role.STUDENT
        );
    }

    public LoginResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);

        if (loginAttemptService.isBlocked(normalizedEmail)) {
            throw new TooManyRequestsException(
                    "TOO_MANY_LOGIN_ATTEMPTS",
                    "Too many failed login attempts. Please try again after 15 minutes."
            );
        }

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(normalizedEmail, request.password())
            );
        } catch (AuthenticationException ex) {
            loginAttemptService.recordFailedAttempt(normalizedEmail);
            log.debug("Failed login attempt for email={}", normalizedEmail);
            throw new UnauthorizedException(INVALID_CREDENTIALS_MESSAGE);
        }

        loginAttemptService.recordSuccess(normalizedEmail);
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new UnauthorizedException(INVALID_CREDENTIALS_MESSAGE));

        String accessToken = jwtService.generateAccessToken(user);
        long expiresInSeconds = jwtProperties.getAccessExpirationMs() / 1000L;

        return new LoginResponse(
                accessToken,
                "Bearer",
                expiresInSeconds,
                userMapper.toResponse(user)
        );
    }
}
