package com.onward.orders;

import com.amazonaws.services.lambda.runtime.events.DynamodbEvent;
import com.amazonaws.services.lambda.runtime.events.models.dynamodb.AttributeValue;
import com.amazonaws.services.lambda.runtime.events.models.dynamodb.StreamRecord;
import com.onward.common.ApiError;
import com.onward.common.InputValidator;
import com.onward.common.events.OrderEvents.OrderPlaced;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrdersTest {

    @Test
    void acceptsAnOrder() {
        CreateOrder.Request r = InputValidator.parse(
                "{\"items\":[{\"name\":\"Coffee beans\",\"quantity\":2}],\"address\":\"12 High Street, Accra\"}",
                CreateOrder.Request.class);
        assertEquals(2, r.items().get(0).quantity());
    }

    @Test
    void rejectsBadOrders() {
        assertTrue(fields("{\"items\":[],\"address\":\"12 High Street\"}").containsKey("items"));
        assertTrue(fields("{\"items\":[{\"name\":\"a\",\"quantity\":1}],\"address\":\"\"}").containsKey("address"));
        assertTrue(fields("{\"items\":[{\"name\":\"a\",\"quantity\":1}],\"address\":\"" + "x".repeat(201) + "\"}").containsKey("address"));
        assertTrue(fields("{\"items\":[{\"name\":\"a\",\"quantity\":1}],\"address\":\"<img src=x onerror=alert(1)>\"}").containsKey("address"));
        String many = String.join(",", java.util.Collections.nCopies(21, "{\"name\":\"a\",\"quantity\":1}"));
        assertTrue(fields("{\"items\":[" + many + "],\"address\":\"12 High Street\"}").containsKey("items"));
    }

    @Test
    void customerCannotChooseTheirOwnId() {
        assertTrue(fields("{\"items\":[{\"name\":\"a\",\"quantity\":1}],\"address\":\"12 High Street\",\"customerId\":\"x\"}")
                .containsKey("customerId"));
    }

    @Test
    void announcesNewOrdersOnly() {
        DynamodbEvent.DynamodbStreamRecord insert = record("INSERT");
        OrderPlaced placed = (OrderPlaced) OrdersEventRelay.toEvent(insert).orElseThrow();
        assertEquals("user-1", placed.customerId());
        assertEquals(List.of("Mug"), placed.items().stream().map(i -> i.name()).toList());
        assertFalse(OrdersEventRelay.toEvent(record("MODIFY")).isPresent());
    }

    private static Map<String, String> fields(String body) {
        return assertThrows(ApiError.class, () -> InputValidator.parse(body, CreateOrder.Request.class)).fieldErrors();
    }

    private static DynamodbEvent.DynamodbStreamRecord record(String eventName) {
        AttributeValue item = new AttributeValue().withM(Map.of("name", new AttributeValue("Mug"), "quantity", new AttributeValue().withN("1")));
        DynamodbEvent.DynamodbStreamRecord record = new DynamodbEvent.DynamodbStreamRecord();
        record.setEventName(eventName);
        record.setDynamodb(new StreamRecord().withNewImage(Map.of(
                "orderId", new AttributeValue("0b6e4f00-1111-4222-8333-444455556666"),
                "customerId", new AttributeValue("user-1"),
                "items", new AttributeValue().withL(List.of(item)),
                "address", new AttributeValue("12 High Street"),
                "createdAt", new AttributeValue("2026-12-10T10:00:00Z"))));
        return record;
    }
}
