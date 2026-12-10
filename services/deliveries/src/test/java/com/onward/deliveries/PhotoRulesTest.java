package com.onward.deliveries;

import com.amazonaws.services.lambda.runtime.events.DynamodbEvent;
import com.amazonaws.services.lambda.runtime.events.models.dynamodb.AttributeValue;
import com.amazonaws.services.lambda.runtime.events.models.dynamodb.StreamRecord;
import com.onward.common.events.OrderEvents.OrderDelivered;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PhotoRulesTest {

    private static final String ORDER = "0b6e4f00-1111-4222-8333-444455556666";
    private static final String OTHER = "9b6e4f00-1111-4222-8333-444455556666";
    private static final String UPLOAD = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

    @Test
    void onlyJpegAndPng() {
        assertTrue(PhotoRules.allowedType("image/jpeg"));
        assertTrue(PhotoRules.allowedType("image/png"));
        assertFalse(PhotoRules.allowedType("image/svg+xml"));
        assertFalse(PhotoRules.allowedType("text/html"));
        assertFalse(PhotoRules.allowedType(null));
    }

    @Test
    void splitsIntoFiveMegabyteParts() {
        assertEquals(1, PhotoRules.partCount(1));
        assertEquals(1, PhotoRules.partCount(5L * 1024 * 1024));
        assertEquals(2, PhotoRules.partCount(5L * 1024 * 1024 + 1));
        assertEquals(5, PhotoRules.partCount(PhotoRules.MAX_BYTES));
        assertThrows(IllegalArgumentException.class, () -> PhotoRules.partCount(PhotoRules.MAX_BYTES + 1));
        assertThrows(IllegalArgumentException.class, () -> PhotoRules.partCount(0));
    }

    @Test
    void keyMustBeOneWeIssuedForThisOrder() {
        String key = PhotoRules.keyFor(ORDER, UPLOAD, "jpg");
        assertTrue(PhotoRules.keyBelongsTo(ORDER, key));
        assertFalse(PhotoRules.keyBelongsTo(OTHER, key));
        assertFalse(PhotoRules.keyBelongsTo(ORDER, "deliveries/" + ORDER + "/../" + OTHER + "/x.jpg"));
        assertFalse(PhotoRules.keyBelongsTo(ORDER, "public/" + UPLOAD + ".jpg"));
        assertFalse(PhotoRules.keyBelongsTo(ORDER, null));
    }

    @Test
    void announcesOnlyTheMoveFromOpenToDelivered() {
        assertTrue(DeliveriesEventRelay.toEvent(change("OPEN", "DELIVERED")).isPresent());
        assertEquals(ORDER, ((OrderDelivered) DeliveriesEventRelay.toEvent(change("OPEN", "DELIVERED")).get()).orderId());
        assertFalse(DeliveriesEventRelay.toEvent(change("DELIVERED", "DELIVERED")).isPresent());
        assertFalse(DeliveriesEventRelay.toEvent(change("OPEN", "OPEN")).isPresent());
    }

    private static DynamodbEvent.DynamodbStreamRecord change(String before, String after) {
        DynamodbEvent.DynamodbStreamRecord record = new DynamodbEvent.DynamodbStreamRecord();
        record.setEventName("MODIFY");
        record.setDynamodb(new StreamRecord()
                .withOldImage(Map.of("orderId", new AttributeValue(ORDER), "status", new AttributeValue(before)))
                .withNewImage(Map.of("orderId", new AttributeValue(ORDER), "status", new AttributeValue(after),
                        "deliveredAt", new AttributeValue("2026-12-10T10:00:00Z"))));
        return record;
    }
}
