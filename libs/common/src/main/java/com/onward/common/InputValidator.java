package com.onward.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Turns untrusted text into a checked Java record, or throws {@link ApiError} with field-level messages.
 * Every request body and every event detail passes through here before any code acts on it.
 */
public final class InputValidator {

    public static final int MAX_BODY_BYTES = 16 * 1024;

    private static final Validator VALIDATOR = Validation.byDefaultProvider()
            .configure()
            .messageInterpolator(new ParameterMessageInterpolator())
            .buildValidatorFactory()
            .getValidator();

    private InputValidator() {
    }

    /** Parses and validates a JSON request body (size limit, strict JSON, Bean Validation constraints). */
    public static <T> T parse(String body, Class<T> type) {
        if (body == null || body.isBlank()) {
            throw ApiError.badRequest("Request body is required", Map.of());
        }
        if (body.getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
            throw ApiError.badRequest("Request body is larger than " + MAX_BODY_BYTES + " bytes", Map.of());
        }
        T value;
        try {
            value = Json.MAPPER.readValue(body, type);
        } catch (UnrecognizedPropertyException e) {
            throw ApiError.badRequest("Unknown field", Map.of(e.getPropertyName(), "is not allowed"));
        } catch (MismatchedInputException e) {
            throw ApiError.badRequest("Field has the wrong type", Map.of(path(e), "has the wrong type"));
        } catch (JsonProcessingException e) {
            throw ApiError.badRequest("Body is not valid JSON", Map.of());
        }
        if (value == null) {
            throw ApiError.badRequest("Request body is required", Map.of());
        }
        check(value);
        return value;
    }

    /** Runs the Bean Validation constraints of an already-built object. */
    public static <T> T check(T value) {
        Set<ConstraintViolation<T>> violations = VALIDATOR.validate(value);
        if (!violations.isEmpty()) {
            Map<String, String> errors = new TreeMap<>();
            violations.forEach(v -> errors.putIfAbsent(v.getPropertyPath().toString(), v.getMessage()));
            throw ApiError.badRequest("Request is not valid", errors);
        }
        return value;
    }

    private static String path(MismatchedInputException e) {
        StringBuilder path = new StringBuilder();
        e.getPath().forEach(ref -> {
            if (ref.getFieldName() != null) {
                path.append(path.isEmpty() ? "" : ".").append(ref.getFieldName());
            } else {
                path.append('[').append(ref.getIndex()).append(']');
            }
        });
        return path.isEmpty() ? "body" : path.toString();
    }
}
