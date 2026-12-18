package com.route.lms.auth.dto;

import com.route.lms.common.validation.EgyptianMobile;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "Student registration request")
public record RegisterRequest(
        @Schema(description = "Student full name", example = "Ahmed Mohamed")
        @NotBlank(message = "Full name is required")
        @Size(min = 3, max = 100, message = "Full name must be between 3 and 100 characters")
        String fullName,

        @Schema(description = "Student email address", example = "ahmed@example.com")
        @NotBlank(message = "Email is required")
        @Email(message = "Email must be valid")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @Schema(description = "Account password (at least 8 chars, 1 letter, 1 digit)", example = "StrongPassword123")
        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 100, message = "Password must be between 8 and 100 characters")
        @Pattern(
                regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$",
                message = "Password must contain at least one letter and one digit"
        )
        String password,

        @Schema(description = "Optional Egyptian mobile number", example = "01012345678")
        @EgyptianMobile
        String phone
) {
}
