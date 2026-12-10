package com.onward.common;

import com.onward.common.events.OrderEvents.Item;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InputValidatorTest {

    record Basket(@NotNull @Size(min = 1, max = 2) List<@Valid @NotNull Item> items) {
    }

    @Test
    void acceptsAValidBody() {
        Basket basket = InputValidator.parse("{\"items\":[{\"name\":\"Mug\",\"quantity\":2}]}", Basket.class);
        assertEquals("Mug", basket.items().get(0).name());
    }

    @Test
    void rejectsUnknownFields() {
        ApiError e = assertThrows(ApiError.class,
                () -> InputValidator.parse("{\"items\":[],\"customerId\":\"someone-else\"}", Basket.class));
        assertEquals(400, e.status());
        assertTrue(e.fieldErrors().containsKey("customerId"));
    }

    @Test
    void rejectsWrongTypes() {
        ApiError e = assertThrows(ApiError.class,
                () -> InputValidator.parse("{\"items\":[{\"name\":\"Mug\",\"quantity\":\"lots\"}]}", Basket.class));
        assertEquals(400, e.status());
    }

    @Test
    void rejectsValuesOutOfRange() {
        ApiError e = assertThrows(ApiError.class,
                () -> InputValidator.parse("{\"items\":[{\"name\":\"Mug\",\"quantity\":0}]}", Basket.class));
        assertTrue(e.fieldErrors().keySet().stream().anyMatch(k -> k.contains("quantity")));
    }

    @Test
    void rejectsMarkupInText() {
        ApiError e = assertThrows(ApiError.class,
                () -> InputValidator.parse("{\"items\":[{\"name\":\"<script>\",\"quantity\":1}]}", Basket.class));
        assertTrue(e.fieldErrors().keySet().stream().anyMatch(k -> k.contains("name")));
    }

    @Test
    void rejectsTooManyItems() {
        String three = "{\"name\":\"a\",\"quantity\":1}";
        ApiError e = assertThrows(ApiError.class,
                () -> InputValidator.parse("{\"items\":[" + three + "," + three + "," + three + "]}", Basket.class));
        assertTrue(e.fieldErrors().containsKey("items"));
    }

    @Test
    void rejectsOversizedAndEmptyBodies() {
        assertEquals(400, assertThrows(ApiError.class, () -> InputValidator.parse("x".repeat(20_000), Basket.class)).status());
        assertEquals(400, assertThrows(ApiError.class, () -> InputValidator.parse("", Basket.class)).status());
        assertEquals(400, assertThrows(ApiError.class, () -> InputValidator.parse("not json", Basket.class)).status());
    }
}
