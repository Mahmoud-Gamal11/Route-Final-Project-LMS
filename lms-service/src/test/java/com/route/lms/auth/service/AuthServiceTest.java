package com.route.lms.auth.service;

import com.route.lms.auth.dto.LoginRequest;
import com.route.lms.auth.dto.LoginResponse;
import com.route.lms.auth.dto.RegisterRequest;
import com.route.lms.common.exception.ConflictException;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private AuthenticationManager authenticationManager;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private JwtProperties jwtProperties;
    private LoginAttemptService loginAttemptService;
    private UserMapper userMapper;
    private UserService userService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtProperties = new JwtProperties();
        jwtProperties.setSecret("dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdmFsaWRhdGlvbi1tdXN0LWJlLTI1Ni1iaXRzLWxvbmc=");
        jwtProperties.setAccessExpirationMs(3600000L);

        jwtService = new JwtService(jwtProperties);
        loginAttemptService = new LoginAttemptService(Clock.fixed(Instant.parse("2026-12-18T10:00:00Z"), ZoneOffset.UTC));
        userMapper = new UserMapper();
        userService = new UserService(userRepository, passwordEncoder, userMapper);
        authService = new AuthService(
                userService,
                userRepository,
                authenticationManager,
                jwtService,
                jwtProperties,
                loginAttemptService,
                userMapper
        );
    }

    @Test
    void registerSuccessHashesPasswordAndAssignsStudentRole() {
        RegisterRequest request = new RegisterRequest(
                "Ahmed Mohamed",
                "Ahmed@Example.com",
                "StrongPassword123",
                "01012345678"
        );

        when(userRepository.existsByEmail("ahmed@example.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(1L);
            return saved;
        });

        UserResponse response = authService.register(request);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User persisted = userCaptor.getValue();

        assertThat(persisted.getEmail()).isEqualTo("ahmed@example.com");
        assertThat(persisted.getRole()).isEqualTo(Role.STUDENT);
        assertThat(persisted.getPassword()).isNotEqualTo("StrongPassword123");
        assertThat(passwordEncoder.matches("StrongPassword123", persisted.getPassword())).isTrue();

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.fullName()).isEqualTo("Ahmed Mohamed");
        assertThat(response.email()).isEqualTo("ahmed@example.com");
        assertThat(response.role()).isEqualTo(Role.STUDENT);
    }

    @Test
    void registerDuplicateEmailThrowsConflictException() {
        RegisterRequest request = new RegisterRequest(
                "Ahmed Mohamed",
                "ahmed@example.com",
                "StrongPassword123",
                "01012345678"
        );

        when(userRepository.existsByEmail("ahmed@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already registered");

        verify(userRepository, never()).save(any());
    }

    @Test
    void loginSuccessReturnsJwtAndSafeUserProfile() {
        User user = new User();
        user.setId(10L);
        user.setFullName("Ahmed Mohamed");
        user.setEmail("ahmed@example.com");
        user.setPassword(passwordEncoder.encode("StrongPassword123"));
        user.setRole(Role.STUDENT);

        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(mock(Authentication.class));
        when(userRepository.findByEmail("ahmed@example.com")).thenReturn(Optional.of(user));

        LoginResponse response = authService.login(new LoginRequest("ahmed@example.com", "StrongPassword123"));

        assertThat(response.accessToken()).isNotBlank();
        assertThat(jwtService.validateToken(response.accessToken())).isTrue();
        assertThat(jwtService.extractEmail(response.accessToken())).isEqualTo("ahmed@example.com");
        assertThat(jwtService.extractRole(response.accessToken())).isEqualTo("STUDENT");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(3600L);
        assertThat(response.user().id()).isEqualTo(10L);
        assertThat(response.user().email()).isEqualTo("ahmed@example.com");
        assertThat(UserResponse.class.getRecordComponents())
                .extracting("name")
                .doesNotContain("password");
    }

    @Test
    void loginInvalidPasswordThrowsUnauthorizedAndRecordsAttempt() {
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("ahmed@example.com", "WrongPass1")))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid email or password");

        assertThat(loginAttemptService.getFailedAttempts("ahmed@example.com")).isEqualTo(1);
    }

    @Test
    void loginUnknownEmailThrowsUnauthorizedWithSameMessage() {
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new BadCredentialsException("User not found"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("unknown@example.com", "StrongPassword123")))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid email or password");

        assertThat(loginAttemptService.getFailedAttempts("unknown@example.com")).isEqualTo(1);
    }

    @Test
    void loginWhenAccountLockedThrowsTooManyRequests() {
        for (int i = 0; i < LoginAttemptService.MAX_ATTEMPTS; i++) {
            loginAttemptService.recordFailedAttempt("locked@example.com");
        }

        assertThatThrownBy(() -> authService.login(new LoginRequest("locked@example.com", "StrongPassword123")))
                .isInstanceOf(TooManyRequestsException.class);

        verify(authenticationManager, never()).authenticate(any());
    }
}
