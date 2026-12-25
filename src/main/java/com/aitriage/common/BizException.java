package com.aitriage.common;

import org.springframework.http.HttpStatus;

public class BizException extends RuntimeException {

    private final HttpStatus status;
    private final String extraCode;

    public BizException(HttpStatus status, String message) {
        this(status, message, null);
    }

    public BizException(HttpStatus status, String message, String extraCode) {
        super(message);
        this.status = status;
        this.extraCode = extraCode;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getExtraCode() {
        return extraCode;
    }

    public static BizException badRequest(String message) {
        return new BizException(HttpStatus.BAD_REQUEST, message);
    }

    public static BizException unauthorized(String message) {
        return new BizException(HttpStatus.UNAUTHORIZED, message);
    }

    public static BizException forbidden(String message) {
        return new BizException(HttpStatus.FORBIDDEN, message);
    }

    public static BizException notFound(String message) {
        return new BizException(HttpStatus.NOT_FOUND, message);
    }

    public static BizException conflict(String message) {
        return new BizException(HttpStatus.CONFLICT, message);
    }

    public static BizException serviceUnavailable(String message) {
        return new BizException(HttpStatus.SERVICE_UNAVAILABLE, message);
    }
}
