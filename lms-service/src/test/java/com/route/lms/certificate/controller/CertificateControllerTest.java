package com.route.lms.certificate.controller;

import com.route.lms.certificate.dto.CertificateVerificationResponse;
import com.route.lms.certificate.service.CertificateService;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.security.config.SecurityConfig;
import com.route.lms.security.filter.RestAccessDeniedHandler;
import com.route.lms.security.filter.RestAuthenticationEntryPoint;
import com.route.lms.security.jwt.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CertificateController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class CertificateControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private CertificateService certificateService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private UserDetailsService userDetailsService;

    @Test
    void verifyCertificateIsPublicAndReturns200WithCertificateDetails() throws Exception {
        when(certificateService.verifyCertificate("AB12CD34")).thenReturn(
                new CertificateVerificationResponse(
                        "Ahmed Mohamed",
                        "Spring Boot Mastery",
                        new BigDecimal("88.50"),
                        LocalDateTime.of(2027, 4, 1, 12, 0)
                )
        );

        mockMvc.perform(get("/api/v1/certificates/verify/AB12CD34"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.studentName").value("Ahmed Mohamed"))
                .andExpect(jsonPath("$.data.courseTitle").value("Spring Boot Mastery"))
                .andExpect(jsonPath("$.data.finalGrade").value(88.50))
                .andExpect(jsonPath("$.data.issuedAt").value("2027-04-01T12:00:00"));
    }

    @Test
    void verifyUnknownCertificateReturns404() throws Exception {
        when(certificateService.verifyCertificate("UNKNOWN1"))
                .thenThrow(new ResourceNotFoundException("CERTIFICATE_NOT_FOUND", "Certificate not found"));

        mockMvc.perform(get("/api/v1/certificates/verify/UNKNOWN1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CERTIFICATE_NOT_FOUND"));
    }
}
