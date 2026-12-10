package com.onward.deliveries;

import com.onward.common.ApiError;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How a delivery is stored. It holds only what a rider needs (items and address), never who the customer is.
 * Open deliveries carry queue=OPEN, which feeds the sparse "open-deliveries" index; completing removes it.
 */
final class DeliveryRecords {

    static final String OPEN = "OPEN";
    static final String DELIVERED = "DELIVERED";

    private DeliveryRecords() {
    }

    static Map<String, AttributeValue> openDelivery(String orderId, AttributeValue items, String address, String placedAt) {
        return Map.of(
                "orderId", s(orderId),
                "items", items,
                "address", s(address),
                "status", s(OPEN),
                "queue", s(OPEN),
                "createdAt", s(placedAt));
    }

    static Map<String, Object> toRiderView(Map<String, AttributeValue> item) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("orderId", item.get("orderId").s());
        view.put("address", item.get("address").s());
        view.put("createdAt", item.get("createdAt").s());
        view.put("items", item.get("items").l().stream()
                .map(i -> Map.of("name", i.m().get("name").s(), "quantity", Integer.parseInt(i.m().get("quantity").n())))
                .toList());
        return view;
    }

    /** Throws 404 if the delivery does not exist and 409 if it is no longer open. */
    static void requireOpen(DynamoDbClient db, String table, String orderId) {
        Map<String, AttributeValue> item = db.getItem(b -> b.tableName(table)
                .key(Map.of("orderId", s(orderId)))
                .projectionExpression("#s")
                .expressionAttributeNames(Map.of("#s", "status"))
                .consistentRead(true)).item();
        if (item == null || item.isEmpty()) {
            throw ApiError.notFound("Delivery not found");
        }
        if (!OPEN.equals(item.get("status").s())) {
            throw ApiError.conflict("Delivery is already completed");
        }
    }

    static AttributeValue s(String value) {
        return AttributeValue.fromS(value);
    }
}
