package com.route.lms.user.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.route.lms.user.entity.Role;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Public user profile representation without sensitive credentials")
public record UserResponse(
        @Schema(description = "User identifier", example = "1")
        Long id,

        @Schema(description = "User full name", example = "Ahmed Mohamed")
        String fullName,

        @Schema(description = "User email address", example = "ahmed@example.com")
        String email,

        @Schema(description = "Egyptian mobile number", example = "01012345678")
        String phone,

        @Schema(description = "Assigned user role", example = "STUDENT")
        Role role,

        @Schema(description = "Account creation timestamp")
        LocalDateTime createdAt
) {
}
