package com.route.lms.security.jwt;

import com.route.lms.security.config.JwtProperties;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    private static final String TEST_SECRET =
            "dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdmFsaWRhdGlvbi1tdXN0LWJlLTI1Ni1iaXRzLWxvbmc=";
    private static final String OTHER_SECRET =
            "b3RoZXItc2VjcmV0LWtleS1mb3Itand0LXZhbGlkYXRpb24tbXVzdC1iZS0yNTYtYml0cw==";

    private JwtProperties jwtProperties;
    private JwtService jwtService;
    private User sampleUser;

    @BeforeEach
    void setUp() {
        jwtProperties = new JwtProperties();
        jwtProperties.setSecret(TEST_SECRET);
        jwtProperties.setAccessExpirationMs(3600000L);
        jwtService = new JwtService(jwtProperties);

        sampleUser = new User();
        sampleUser.setId(42L);
        sampleUser.setEmail("student@route.com");
        sampleUser.setRole(Role.STUDENT);
    }

    @Test
    void validTokenExtractsIdentityAndRole() {
        String token = jwtService.generateAccessToken(sampleUser);

        assertThat(jwtService.validateToken(token)).isTrue();
        assertThat(jwtService.extractEmail(token)).isEqualTo("student@route.com");
        assertThat(jwtService.extractUserId(token)).isEqualTo(42L);
        assertThat(jwtService.extractRole(token)).isEqualTo("STUDENT");
    }

    @Test
    void expiredTokenIsRejected() {
        SecretKey key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(TEST_SECRET));
        String expiredToken = Jwts.builder()
                .subject("student@route.com")
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() - 5_000))
                .signWith(key)
                .compact();

        assertThat(jwtService.validateToken(expiredToken)).isFalse();
    }

    @Test
    void invalidSignatureTokenIsRejected() {
        SecretKey wrongKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(OTHER_SECRET));
        String tokenWithWrongSig = Jwts.builder()
                .subject("student@route.com")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(wrongKey)
                .compact();

        assertThat(jwtService.validateToken(tokenWithWrongSig)).isFalse();
    }

    @Test
    void malformedAndBlankTokensAreRejected() {
        assertThat(jwtService.validateToken("not.a.valid.jwt")).isFalse();
        assertThat(jwtService.validateToken("")).isFalse();
        assertThat(jwtService.validateToken(null)).isFalse();
    }
}
