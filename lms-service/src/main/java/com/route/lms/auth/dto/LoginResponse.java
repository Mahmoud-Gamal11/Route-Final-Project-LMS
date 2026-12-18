package com.route.lms.auth.dto;

import com.route.lms.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "JWT authentication response")
public record LoginResponse(
        @Schema(description = "Signed JWT access token")
        String accessToken,

        @Schema(description = "Token type", example = "Bearer")
        String tokenType,

        @Schema(description = "Access token lifetime in seconds", example = "3600")
        long expiresIn,

        @Schema(description = "Authenticated user profile")
        UserResponse user
) {
}
