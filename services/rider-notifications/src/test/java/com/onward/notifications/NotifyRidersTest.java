package com.onward.notifications;

import com.onward.common.events.OrderEvents.Item;
import com.onward.common.events.OrderEvents.OrderPlaced;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotifyRidersTest {

    @Test
    void riderEmailHasWhatToDeliverButNotWhoOrdered() {
        String message = NotifyRiders.message(new OrderPlaced("0b6e4f00-1111-4222-8333-444455556666", "customer-sub-123",
                List.of(new Item("Mug", 2)), "12 High Street", "2026-12-10T10:00:00Z"));
        assertTrue(message.contains("2 x Mug"));
        assertTrue(message.contains("12 High Street"));
        assertFalse(message.contains("customer-sub-123"));
    }
}
