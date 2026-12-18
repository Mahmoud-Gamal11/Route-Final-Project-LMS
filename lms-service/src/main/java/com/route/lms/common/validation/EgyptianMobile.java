package com.route.lms.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Constraint(validatedBy = EgyptianMobileValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface EgyptianMobile {

    String message() default "Invalid Egyptian mobile number (expected 010/011/012/015 followed by 8 digits)";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
