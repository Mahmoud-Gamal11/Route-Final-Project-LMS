package com.route.lms.user.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.route.lms.security.jwt.JwtService;
import com.route.lms.user.dto.CreateInstructorRequest;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
    }

    @Test
    void getMeWithoutTokenReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void getMeWithMalformedTokenReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void getMeWithValidTokenReturnsAuthenticatedUserWithoutPassword() throws Exception {
        User student = createUser("Student User", "student@route.com", Role.STUDENT);
        String token = jwtService.generateAccessToken(student);

        mockMvc.perform(get("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(student.getId()))
                .andExpect(jsonPath("$.data.fullName").value("Student User"))
                .andExpect(jsonPath("$.data.email").value("student@route.com"))
                .andExpect(jsonPath("$.data.role").value("STUDENT"))
                .andExpect(jsonPath("$.data.password").doesNotExist());
    }

    @Test
    void adminCanCreateInstructorAtAdminUsersEndpoint() throws Exception {
        User admin = createUser("Admin User", "admin@route.com", Role.ADMIN);
        String adminToken = jwtService.generateAccessToken(admin);

        CreateInstructorRequest request = new CreateInstructorRequest(
                "Dr. Sara Ali",
                "sara@route.com",
                "Instructor123",
                "01012345678"
        );

        mockMvc.perform(post("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id", notNullValue()))
                .andExpect(jsonPath("$.data.email").value("sara@route.com"))
                .andExpect(jsonPath("$.data.role").value("INSTRUCTOR"))
                .andExpect(jsonPath("$.data.password").doesNotExist());
    }

    @Test
    void unauthenticatedReceives401WhenCreatingInstructor() throws Exception {
        CreateInstructorRequest request = new CreateInstructorRequest(
                "Dr. Sara Ali",
                "sara-unauth@route.com",
                "Instructor123",
                "01012345678"
        );

        mockMvc.perform(post("/api/v1/admin/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void studentReceives403WhenCreatingInstructor() throws Exception {
        User student = createUser("Student User", "student2@route.com", Role.STUDENT);
        String studentToken = jwtService.generateAccessToken(student);

        CreateInstructorRequest request = new CreateInstructorRequest(
                "Dr. Sara Ali",
                "sara2@route.com",
                "Instructor123",
                "01012345678"
        );

        mockMvc.perform(post("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void instructorReceives403WhenCreatingInstructor() throws Exception {
        User instructor = createUser("Instructor User", "instructor@route.com", Role.INSTRUCTOR);
        String instructorToken = jwtService.generateAccessToken(instructor);

        CreateInstructorRequest request = new CreateInstructorRequest(
                "Dr. Sara Ali",
                "sara3@route.com",
                "Instructor123",
                "01012345678"
        );

        mockMvc.perform(post("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + instructorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void duplicateEmailReturns409WhenCreatingInstructor() throws Exception {
        User admin = createUser("Admin User", "admin-dup@route.com", Role.ADMIN);
        createUser("Existing User", "sara-dup@route.com", Role.INSTRUCTOR);
        String adminToken = jwtService.generateAccessToken(admin);

        CreateInstructorRequest request = new CreateInstructorRequest(
                "Dr. Sara Ali",
                "sara-dup@route.com",
                "Instructor123",
                "01012345678"
        );

        mockMvc.perform(post("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
    }

    @Test
    void invalidRequestReturns400WhenCreatingInstructor() throws Exception {
        User admin = createUser("Admin User", "admin-bad@route.com", Role.ADMIN);
        String adminToken = jwtService.generateAccessToken(admin);

        CreateInstructorRequest request = new CreateInstructorRequest(
                "",
                "not-an-email",
                "123",
                null
        );

        mockMvc.perform(post("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void legacyInstructorsRouteIsNoLongerExposed() throws Exception {
        User admin = createUser("Admin User", "admin-old@route.com", Role.ADMIN);
        String adminToken = jwtService.generateAccessToken(admin);

        CreateInstructorRequest request = new CreateInstructorRequest(
                "Dr. Old Route",
                "old-route@route.com",
                "Instructor123",
                "01012345678"
        );

        mockMvc.perform(post("/api/v1/users/instructors")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound());
    }

    private User createUser(String fullName, String email, Role role) {
        User user = new User();
        user.setFullName(fullName);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode("StrongPassword123"));
        user.setRole(role);
        return userRepository.save(user);
    }
}
