package com.onward.common.events;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * The two events on the bus, and their schemas. Producers build them; every consumer re-checks them.
 * They never carry a customer's email or name: only the opaque Cognito user ID.
 */
public final class OrderEvents {

    public static final String SOURCE_ORDERS = "onward.orders";
    public static final String SOURCE_DELIVERIES = "onward.deliveries";
    public static final String ORDER_PLACED = "OrderPlaced";
    public static final String ORDER_DELIVERED = "OrderDelivered";

    static final String UUID = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$";

    private OrderEvents() {
    }

    public record Item(
            @NotBlank @Size(max = 80) @Pattern(regexp = "^[^\\p{Cntrl}<>]*$") String name,
            @NotNull @Min(1) @Max(99) Integer quantity) {
    }

    public record OrderPlaced(
            @NotNull @Pattern(regexp = UUID) String orderId,
            @NotBlank @Size(max = 64) String customerId,
            @NotNull @Size(min = 1, max = 20) List<@Valid @NotNull Item> items,
            @NotBlank @Size(max = 200) String address,
            @NotBlank String placedAt) {
    }

    public record OrderDelivered(
            @NotNull @Pattern(regexp = UUID) String orderId,
            @NotBlank String deliveredAt) {
    }
}
