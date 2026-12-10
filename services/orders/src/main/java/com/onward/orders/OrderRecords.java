package com.onward.orders;

import com.onward.common.events.OrderEvents.Item;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** How an order is stored in the orders table, and how it is shown back to its customer. */
final class OrderRecords {

    static final String WAITING = "WAITING";
    static final String DELIVERED = "DELIVERED";

    private OrderRecords() {
    }

    static Map<String, AttributeValue> toItem(String orderId, String customerId, List<Item> items, String address, String now) {
        return Map.of(
                "orderId", s(orderId),
                "customerId", s(customerId),
                "items", AttributeValue.fromL(items.stream()
                        .map(i -> AttributeValue.fromM(Map.of("name", s(i.name()), "quantity", AttributeValue.fromN(i.quantity().toString()))))
                        .toList()),
                "address", s(address),
                "status", s(WAITING),
                "createdAt", s(now));
    }

    /** The customer's own view: no internal IDs other than the order ID. */
    static Map<String, Object> toView(Map<String, AttributeValue> item) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("orderId", item.get("orderId").s());
        view.put("status", item.get("status").s());
        view.put("createdAt", item.get("createdAt").s());
        view.put("address", item.get("address").s());
        view.put("items", item.get("items").l().stream()
                .map(i -> Map.of("name", i.m().get("name").s(), "quantity", Integer.parseInt(i.m().get("quantity").n())))
                .toList());
        if (item.containsKey("deliveredAt")) {
            view.put("deliveredAt", item.get("deliveredAt").s());
        }
        return view;
    }

    static AttributeValue s(String value) {
        return AttributeValue.fromS(value);
    }
}
