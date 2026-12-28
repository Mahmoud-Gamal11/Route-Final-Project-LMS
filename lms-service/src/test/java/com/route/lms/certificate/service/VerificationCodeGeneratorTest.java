package com.route.lms.certificate.service;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class VerificationCodeGeneratorTest {

    private final VerificationCodeGenerator generator = new VerificationCodeGenerator();

    @Test
    void generatesEightCharacterUppercaseAlphanumericCodes() {
        Set<String> generated = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            String code = generator.generate();
            assertThat(code).matches("^[A-Z0-9]{8}$");
            generated.add(code);
        }
        assertThat(generated.size()).isGreaterThan(45);
    }
}
