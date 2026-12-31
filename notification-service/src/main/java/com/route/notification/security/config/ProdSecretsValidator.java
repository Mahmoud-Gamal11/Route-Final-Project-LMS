package com.route.notification.security.config;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Fails fast on startup under the {@code prod} profile if any security-sensitive
 * credential (JWT secret, internal API key, or database password) is blank or still
 * set to a development default from {@code docker-compose.yml}.
 */
@Component
@Profile("prod")
public class ProdSecretsValidator {

    public static final String DEV_JWT_SECRET =
            "Y2hhbmdlLXRoaXMtdG8tYS1zZWN1cmUtMjU2LWJpdC1iYXNlNjQtc2VjcmV0LWtleS1mb3ItZGV2LW9ubHk=";
    public static final String DEV_INTERNAL_API_KEY = "change-me-internal-api-key-dev";
    public static final String DEV_NOTIFY_DB_PASSWORD = "ChangeMeNotifyPassword123";

    private final String jwtSecret;
    private final String internalApiKey;
    private final String dbPassword;

    public ProdSecretsValidator(
            @Value("${app.security.jwt.secret:}") String jwtSecret,
            @Value("${app.security.internal-api-key:}") String internalApiKey,
            @Value("${spring.datasource.password:}") String dbPassword
    ) {
        this.jwtSecret = jwtSecret;
        this.internalApiKey = internalApiKey;
        this.dbPassword = dbPassword;
    }

    @PostConstruct
    public void validate() {
        rejectBlankOrDefault("JWT_SECRET", jwtSecret, DEV_JWT_SECRET);
        rejectBlankOrDefault("INTERNAL_API_KEY", internalApiKey, DEV_INTERNAL_API_KEY);
        rejectBlankOrDefault("NOTIFY_DB_PASSWORD", dbPassword, DEV_NOTIFY_DB_PASSWORD);
    }

    private void rejectBlankOrDefault(String name, String value, String devDefault) {
        if (value == null || value.isBlank() || devDefault.equals(value.trim())) {
            throw new IllegalStateException(
                    "Refusing to start notification-service in 'prod' profile: " + name
                            + " must be explicitly configured and must not use the development default."
            );
        }
    }
}
