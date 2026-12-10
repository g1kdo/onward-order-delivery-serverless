package com.onward.deliveries;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.DynamodbEvent;
import com.amazonaws.services.lambda.runtime.events.StreamsEventResponse;
import com.onward.common.Aws;
import com.onward.common.events.OrderEvents;
import com.onward.common.events.OrderEvents.OrderDelivered;
import com.onward.common.events.StreamImage;
import com.onward.common.events.StreamRelay;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;

import java.util.Optional;

/** Reads the deliveries stream and publishes OrderDelivered when a delivery moves from OPEN to DELIVERED. */
public class DeliveriesEventRelay implements RequestHandler<DynamodbEvent, StreamsEventResponse> {

    private final StreamRelay relay = new StreamRelay(
            EventBridgeClient.builder().httpClient(Aws.HTTP).build(),
            Aws.env("EVENT_BUS_NAME"), OrderEvents.SOURCE_DELIVERIES, OrderEvents.ORDER_DELIVERED,
            DeliveriesEventRelay::toEvent);

    @Override
    public StreamsEventResponse handleRequest(DynamodbEvent event, Context context) {
        return relay.handle(event, context);
    }

    static Optional<Object> toEvent(DynamodbEvent.DynamodbStreamRecord record) {
        if (!"MODIFY".equals(record.getEventName())) {
            return Optional.empty();
        }
        var before = record.getDynamodb().getOldImage();
        var after = record.getDynamodb().getNewImage();
        boolean justDelivered = DeliveryRecords.OPEN.equals(StreamImage.string(before, "status"))
                && DeliveryRecords.DELIVERED.equals(StreamImage.string(after, "status"));
        if (!justDelivered) {
            return Optional.empty();
        }
        return Optional.of(new OrderDelivered(StreamImage.string(after, "orderId"), StreamImage.string(after, "deliveredAt")));
    }
}
