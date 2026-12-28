package com.route.lms.certificate.controller;

import com.route.lms.certificate.dto.CertificateVerificationResponse;
import com.route.lms.certificate.service.CertificateService;
import com.route.lms.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/certificates")
@RequiredArgsConstructor
@Tag(name = "Certificates", description = "Public certificate verification")
public class CertificateController {

    private final CertificateService certificateService;

    @GetMapping("/verify/{code}")
    @Operation(summary = "Verify a certificate publicly by its 8-character verification code")
    public ResponseEntity<ApiResponse<CertificateVerificationResponse>> verifyCertificate(@PathVariable String code) {
        CertificateVerificationResponse response = certificateService.verifyCertificate(code);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }
}
