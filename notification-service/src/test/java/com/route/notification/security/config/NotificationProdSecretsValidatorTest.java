package com.route.notification.security.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationProdSecretsValidatorTest {

    private static final String SAFE_JWT = "c3Ryb25nLXByb2Qtand0LXNlY3JldC1rZXktbXVzdC1iZS1hdC1sZWFzdC0yNTYtYml0cw==";
    private static final String SAFE_INTERNAL_KEY = "strong-prod-internal-key-987654";
    private static final String SAFE_DB_PASS = "StrongProdNotifyPass!987";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ProdSecretsValidator.class);

    @Test
    void prodRefusesDevJwtSecret() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=prod",
                        "app.security.jwt.secret=" + ProdSecretsValidator.DEV_JWT_SECRET,
                        "app.security.internal-api-key=" + SAFE_INTERNAL_KEY,
                        "spring.datasource.password=" + SAFE_DB_PASS
                )
                .run(ctx -> assertThat(ctx).hasFailed()
                        .getFailure()
                        .hasRootCauseInstanceOf(IllegalStateException.class)
                        .hasRootCauseMessage("Refusing to start notification-service in 'prod' profile: JWT_SECRET must be explicitly configured and must not use the development default."));
    }

    @Test
    void prodRefusesDevInternalApiKey() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=prod",
                        "app.security.jwt.secret=" + SAFE_JWT,
                        "app.security.internal-api-key=" + ProdSecretsValidator.DEV_INTERNAL_API_KEY,
                        "spring.datasource.password=" + SAFE_DB_PASS
                )
                .run(ctx -> assertThat(ctx).hasFailed()
                        .getFailure()
                        .hasRootCauseInstanceOf(IllegalStateException.class)
                        .hasRootCauseMessage("Refusing to start notification-service in 'prod' profile: INTERNAL_API_KEY must be explicitly configured and must not use the development default."));
    }

    @Test
    void prodRefusesDevDbPassword() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=prod",
                        "app.security.jwt.secret=" + SAFE_JWT,
                        "app.security.internal-api-key=" + SAFE_INTERNAL_KEY,
                        "spring.datasource.password=" + ProdSecretsValidator.DEV_NOTIFY_DB_PASSWORD
                )
                .run(ctx -> assertThat(ctx).hasFailed()
                        .getFailure()
                        .hasRootCauseInstanceOf(IllegalStateException.class)
                        .hasRootCauseMessage("Refusing to start notification-service in 'prod' profile: NOTIFY_DB_PASSWORD must be explicitly configured and must not use the development default."));
    }

    @Test
    void prodStartsWhenAllSecretsAreNonDefault() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=prod",
                        "app.security.jwt.secret=" + SAFE_JWT,
                        "app.security.internal-api-key=" + SAFE_INTERNAL_KEY,
                        "spring.datasource.password=" + SAFE_DB_PASS
                )
                .run(ctx -> assertThat(ctx).hasNotFailed().hasSingleBean(ProdSecretsValidator.class));
    }

    @Test
    void devProfileAllowsDevDefaults() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "app.security.jwt.secret=" + ProdSecretsValidator.DEV_JWT_SECRET,
                        "app.security.internal-api-key=" + ProdSecretsValidator.DEV_INTERNAL_API_KEY,
                        "spring.datasource.password=" + ProdSecretsValidator.DEV_NOTIFY_DB_PASSWORD
                )
                .run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(ProdSecretsValidator.class));
    }
}
