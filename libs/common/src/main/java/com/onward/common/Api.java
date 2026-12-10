package com.onward.common;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.lambda.powertools.logging.PowertoolsLogging;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Wraps every HTTP handler: structured logging, a second role check after the API's JWT authorizer
 * (defence in depth), the caller's identity taken only from the token, and safe error responses.
 */
public final class Api {

    public static final String CUSTOMERS = "customers";
    public static final String RIDERS = "riders";

    private static final Logger LOG = LoggerFactory.getLogger(Api.class);
    private static final Pattern UUID = Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    private Api() {
    }

    /** Who is calling, as proven by the access token that API Gateway already verified. */
    public record Caller(String userId, String group) {
    }

    public static APIGatewayV2HTTPResponse handle(APIGatewayV2HTTPEvent event, Context context, String requiredGroup,
                                                  Function<Caller, APIGatewayV2HTTPResponse> work) {
        return PowertoolsLogging.withLogging(context, () -> {
            try {
                return work.apply(caller(event, requiredGroup));
            } catch (ApiError e) {
                LOG.info("Request rejected: status={} reason={} fields={}", e.status(), e.getMessage(), e.fieldErrors().keySet());
                return error(e);
            } catch (RuntimeException e) {
                LOG.error("Request failed", e);
                return json(500, Map.of("message", "Something went wrong. Please try again."));
            }
        });
    }

    static Caller caller(APIGatewayV2HTTPEvent event, String requiredGroup) {
        Map<String, String> claims = claims(event);
        String userId = claims.get("sub");
        if (userId == null || userId.isBlank()) {
            throw ApiError.forbidden("No signed-in user");
        }
        if (!roleOf(groups(claims.get("cognito:groups"))).equals(requiredGroup)) {
            throw ApiError.forbidden("This action is not allowed for your role");
        }
        return new Caller(userId, requiredGroup);
    }

    /** Riders are only ever created by the template; everyone else who signs in is a customer. */
    public static String roleOf(java.util.List<String> groups) {
        return groups.contains(RIDERS) ? RIDERS : CUSTOMERS;
    }

    /**
     * HTTP API hands JWT array claims over as a string such as "[riders]" or "[a b]".
     * A user with no group is a customer (first Google sign-in before the group is attached).
     */
    static java.util.List<String> groups(String raw) {
        if (raw == null || raw.isBlank()) {
            return java.util.List.of();
        }
        return Arrays.stream(raw.replace("[", "").replace("]", "").replace("\"", "").split("[,\\s]+"))
                .filter(s -> !s.isBlank())
                .toList();
    }

    private static Map<String, String> claims(APIGatewayV2HTTPEvent event) {
        try {
            Map<String, String> claims = event.getRequestContext().getAuthorizer().getJwt().getClaims();
            return claims == null ? Map.of() : claims;
        } catch (NullPointerException e) {
            return Map.of();
        }
    }

    /** Reads a path parameter that must be a UUID (order IDs), so nothing else reaches a database key. */
    public static String uuidPathParameter(APIGatewayV2HTTPEvent event, String name) {
        String value = event.getPathParameters() == null ? null : event.getPathParameters().get(name);
        if (value == null || !UUID.matcher(value).matches()) {
            throw ApiError.badRequest("Invalid path parameter", Map.of(name, "must be a UUID"));
        }
        return value;
    }

    /** The raw request body as text (HTTP API base64-encodes bodies it does not treat as text). */
    public static String body(APIGatewayV2HTTPEvent event) {
        if (event.getBody() != null && event.getIsBase64Encoded()) {
            return new String(java.util.Base64.getDecoder().decode(event.getBody()), java.nio.charset.StandardCharsets.UTF_8);
        }
        return event.getBody();
    }

    public static boolean isUuid(String value) {
        return value != null && UUID.matcher(value).matches();
    }

    public static APIGatewayV2HTTPResponse json(int status, Object body) {
        return APIGatewayV2HTTPResponse.builder()
                .withStatusCode(status)
                .withHeaders(Map.of("Content-Type", "application/json", "Cache-Control", "no-store"))
                .withBody(Json.write(body))
                .build();
    }

    private static APIGatewayV2HTTPResponse error(ApiError e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", e.getMessage());
        if (!e.fieldErrors().isEmpty()) {
            body.put("fieldErrors", e.fieldErrors());
        }
        return json(e.status(), body);
    }
}
