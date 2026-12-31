package com.route.notification.common.exception;

import com.route.notification.security.filter.JwtService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationExceptionHandlerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private GlobalExceptionHandler exceptionHandler;

    @Value("${app.security.jwt.secret}")
    private String jwtSecret;

    @Value("${app.security.internal-api-key}")
    private String internalApiKey;

    @Test
    void unknownEndpointReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/does-not-exist")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void wrongHttpMethodReturns405() throws Exception {
        mockMvc.perform(delete("/api/v1/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void unsupportedMediaTypeReturns415() throws Exception {
        mockMvc.perform(post("/internal/notifications")
                        .header("X-Internal-Key", internalApiKey)
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void dataIntegrityViolationReturns409WithoutLeakingSql() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/internal/notifications");
        DataIntegrityViolationException ex = new DataIntegrityViolationException(
                "ORA-02290: check constraint (NOTIFY.CHK_NOTIFICATIONS_TYPE) violated"
        );

        var response = exceptionHandler.handleDataIntegrityViolation(ex, req);
        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("DATA_INTEGRITY_CONFLICT");
        assertThat(response.getBody().message()).doesNotContain("ORA-02290", "CHK_NOTIFICATIONS_TYPE");
    }

    private String studentToken() {
        return Jwts.builder()
                .subject("student@route.com")
                .claim("userId", 10L)
                .claim("role", "STUDENT")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtSecret)))
                .compact();
    }
}
