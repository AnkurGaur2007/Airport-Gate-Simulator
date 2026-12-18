package com.gateexpectations.web;

import java.util.Map;

/** Error with an HTTP status and a stable API error code. */
public final class ApiException extends RuntimeException {
    private final int status;
    private final String code;
    private final transient Map<String, Object> details;

    public ApiException(int status, String code, String message) {
        this(status, code, message, null);
    }

    public ApiException(int status, String code, String message, Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public Map<String, Object> details() {
        return details;
    }

    public static ApiException notFound(String code, String message) {
        return new ApiException(404, code, message);
    }

    public static ApiException validation(String message) {
        return new ApiException(422, "VALIDATION_FAILED", message);
    }
}
