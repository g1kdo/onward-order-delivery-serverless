package com.onward.common.events;

import com.amazonaws.services.lambda.runtime.events.models.dynamodb.AttributeValue;

import java.util.List;
import java.util.Map;

/** Reads values out of a DynamoDB stream image (the Lambda event model, not the SDK one). */
public final class StreamImage {

    private StreamImage() {
    }

    public static String string(Map<String, AttributeValue> image, String name) {
        if (image == null) {
            return null;
        }
        AttributeValue value = image.get(name);
        return value == null ? null : value.getS();
    }

    /** Items are stored as a list of maps {name: S, quantity: N}. */
    public static List<OrderEvents.Item> items(Map<String, AttributeValue> image) {
        AttributeValue value = image == null ? null : image.get("items");
        if (value == null || value.getL() == null) {
            return List.of();
        }
        return value.getL().stream()
                .map(AttributeValue::getM)
                .map(m -> new OrderEvents.Item(m.get("name").getS(), Integer.valueOf(m.get("quantity").getN())))
                .toList();
    }
}
