package com.route.lms.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.regex.Pattern;

public class EgyptianMobileValidator implements ConstraintValidator<EgyptianMobile, String> {

    private static final Pattern EGYPTIAN_MOBILE_PATTERN = Pattern.compile("^01[0125][0-9]{8}$");

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true;
        }
        return EGYPTIAN_MOBILE_PATTERN.matcher(value).matches();
    }
}
