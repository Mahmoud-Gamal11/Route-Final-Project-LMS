package com.route.lms.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies that the production profile exposes public Swagger UI & OpenAPI docs
 * while keeping protected business endpoints strictly gated by JWT authentication.
 */
@SpringBootTest(properties = {
        "LMS_DB_URL=jdbc:h2:mem:prodswaggertest;MODE=Oracle;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        "LMS_DB_USER=sa",
        "LMS_DB_PASSWORD=prod-swagger-test-pass",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.cache.type=simple",
        "JWT_SECRET=dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdmFsaWRhdGlvbi1tdXN0LWJlLTI1Ni1iaXRzLWxvbmc=",
        "INTERNAL_API_KEY=test-internal-key"
})
@AutoConfigureMockMvc
@ActiveProfiles("prod")
class ProdSwaggerSecurityTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private Environment environment;

    @Test
    void prodProfileEnablesSwaggerUiAndApiDocsWhileEnforcingJwtOnBusinessEndpoints() throws Exception {
        assertThat(environment.getProperty("springdoc.swagger-ui.enabled", Boolean.class)).isTrue();
        assertThat(environment.getProperty("springdoc.api-docs.enabled", Boolean.class)).isTrue();

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth").exists());

        mockMvc.perform(get("/api/v1/courses"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }
}
