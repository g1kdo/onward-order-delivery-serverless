package com.onward.common.events;

import com.onward.common.events.OrderEvents.OrderDelivered;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EventEnvelopeTest {

    private static final String ORDER_ID = "0b6e4f00-1111-4222-8333-444455556666";

    @Test
    void readsAnEventBridgeEnvelope() {
        String body = "{\"version\":\"0\",\"id\":\"e1\",\"detail-type\":\"OrderDelivered\",\"source\":\"onward.deliveries\","
                + "\"account\":\"1\",\"time\":\"t\",\"region\":\"eu-west-1\",\"resources\":[],"
                + "\"detail\":{\"orderId\":\"" + ORDER_ID + "\",\"deliveredAt\":\"2026-12-10T10:00:00Z\"}}";
        EventEnvelope envelope = EventEnvelope.parse(body);
        assertEquals("OrderDelivered", envelope.detailType());
        assertEquals(ORDER_ID, envelope.detailAs(OrderDelivered.class).orderId());
    }

    @Test
    void notJsonIsMalformed() {
        assertThrows(MalformedEvent.class, () -> EventEnvelope.parse("hello"));
    }

    @Test
    void missingDetailIsMalformed() {
        assertThrows(MalformedEvent.class, () -> EventEnvelope.parse("{\"detail-type\":\"OrderDelivered\"}"));
    }

    @Test
    void detailThatBreaksTheSchemaIsMalformed() {
        EventEnvelope badId = EventEnvelope.parse("{\"detail-type\":\"OrderDelivered\",\"detail\":{\"orderId\":\"42\",\"deliveredAt\":\"t\"}}");
        assertThrows(MalformedEvent.class, () -> badId.detailAs(OrderDelivered.class));
        EventEnvelope extraField = EventEnvelope.parse("{\"detail-type\":\"OrderDelivered\",\"detail\":{\"orderId\":\""
                + ORDER_ID + "\",\"deliveredAt\":\"t\",\"email\":\"a@b.c\"}}");
        assertThrows(MalformedEvent.class, () -> extraField.detailAs(OrderDelivered.class));
    }
}
