package com.route.lms.common.exception;

import lombok.Getter;

@Getter
public class TooManyRequestsException extends RuntimeException {

    private final String code;

    public TooManyRequestsException(String code, String message) {
        super(message);
        this.code = code;
    }
}
