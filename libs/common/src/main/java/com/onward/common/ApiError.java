package com.onward.common;

import java.util.Map;

/** An expected failure that becomes a 4xx response with a safe message (never a stack trace). */
public final class ApiError extends RuntimeException {

    private final int status;
    private final Map<String, String> fieldErrors;

    private ApiError(int status, String message, Map<String, String> fieldErrors) {
        super(message, null, false, false);
        this.status = status;
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    public static ApiError badRequest(String message, Map<String, String> fieldErrors) {
        return new ApiError(400, message, fieldErrors);
    }

    public static ApiError forbidden(String message) {
        return new ApiError(403, message, Map.of());
    }

    public static ApiError notFound(String message) {
        return new ApiError(404, message, Map.of());
    }

    public static ApiError conflict(String message) {
        return new ApiError(409, message, Map.of());
    }

    public int status() {
        return status;
    }

    public Map<String, String> fieldErrors() {
        return fieldErrors;
    }
}
