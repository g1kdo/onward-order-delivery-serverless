package com.onward.common;

import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent.RequestContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiTest {

    private static APIGatewayV2HTTPEvent withClaims(Map<String, String> claims) {
        RequestContext.Authorizer.JWT jwt = RequestContext.Authorizer.JWT.builder().withClaims(claims).build();
        RequestContext context = RequestContext.builder()
                .withAuthorizer(RequestContext.Authorizer.builder().withJwt(jwt).build())
                .build();
        return APIGatewayV2HTTPEvent.builder().withRequestContext(context).build();
    }

    @Test
    void readsGroupsAsHttpApiSendsThem() {
        assertEquals(List.of("riders"), Api.groups("[riders]"));
        assertEquals(List.of("customers", "riders"), Api.groups("[customers riders]"));
        assertEquals(List.of(), Api.groups(null));
    }

    @Test
    void riderIsOnlyARiderWhenInTheRidersGroup() {
        assertEquals(Api.RIDERS, Api.roleOf(List.of("riders")));
        assertEquals(Api.CUSTOMERS, Api.roleOf(List.of("customers")));
        assertEquals(Api.CUSTOMERS, Api.roleOf(List.of())); // first Google sign-in, before the group is attached
    }

    @Test
    void takesTheUserIdFromTheTokenOnly() {
        Api.Caller caller = Api.caller(withClaims(Map.of("sub", "user-1", "cognito:groups", "[customers]")), Api.CUSTOMERS);
        assertEquals("user-1", caller.userId());
    }

    @Test
    void refusesTheWrongRole() {
        ApiError e = assertThrows(ApiError.class,
                () -> Api.caller(withClaims(Map.of("sub", "user-1", "cognito:groups", "[customers]")), Api.RIDERS));
        assertEquals(403, e.status());
        assertThrows(ApiError.class,
                () -> Api.caller(withClaims(Map.of("sub", "rider-1", "cognito:groups", "[riders]")), Api.CUSTOMERS));
    }

    @Test
    void refusesARequestWithoutAUser() {
        assertEquals(403, assertThrows(ApiError.class, () -> Api.caller(new APIGatewayV2HTTPEvent(), Api.CUSTOMERS)).status());
    }

    @Test
    void acceptsOnlyUuidPathParameters() {
        assertTrue(Api.isUuid("0b6e4f00-1111-4222-8333-444455556666"));
        assertFalse(Api.isUuid("../other-order"));
        APIGatewayV2HTTPEvent event = APIGatewayV2HTTPEvent.builder().withPathParameters(Map.of("orderId", "x' OR 1=1")).build();
        assertEquals(400, assertThrows(ApiError.class, () -> Api.uuidPathParameter(event, "orderId")).status());
    }
}
