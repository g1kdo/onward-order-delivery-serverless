package com.onward.orders;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.DynamodbEvent;
import com.amazonaws.services.lambda.runtime.events.StreamsEventResponse;
import com.amazonaws.services.lambda.runtime.events.models.dynamodb.AttributeValue;
import com.onward.common.Aws;
import com.onward.common.events.OrderEvents;
import com.onward.common.events.OrderEvents.OrderPlaced;
import com.onward.common.events.StreamImage;
import com.onward.common.events.StreamRelay;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;

import java.util.Map;
import java.util.Optional;

/** Reads new orders from the orders table stream and publishes OrderPlaced (no email or name in it). */
public class OrdersEventRelay implements RequestHandler<DynamodbEvent, StreamsEventResponse> {

    private final StreamRelay relay = new StreamRelay(
            EventBridgeClient.builder().httpClient(Aws.HTTP).build(),
            Aws.env("EVENT_BUS_NAME"), OrderEvents.SOURCE_ORDERS, OrderEvents.ORDER_PLACED,
            OrdersEventRelay::toEvent);

    @Override
    public StreamsEventResponse handleRequest(DynamodbEvent event, Context context) {
        return relay.handle(event, context);
    }

    static Optional<Object> toEvent(DynamodbEvent.DynamodbStreamRecord record) {
        if (!"INSERT".equals(record.getEventName())) {
            return Optional.empty(); // only a new order is an OrderPlaced; status changes are not re-announced
        }
        Map<String, AttributeValue> image = record.getDynamodb().getNewImage();
        return Optional.of(new OrderPlaced(
                StreamImage.string(image, "orderId"),
                StreamImage.string(image, "customerId"),
                StreamImage.items(image),
                StreamImage.string(image, "address"),
                StreamImage.string(image, "createdAt")));
    }
}
