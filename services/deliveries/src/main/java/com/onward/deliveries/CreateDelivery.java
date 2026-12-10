package com.onward.deliveries;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.onward.common.Aws;
import com.onward.common.events.EventEnvelope;
import com.onward.common.events.MalformedEvent;
import com.onward.common.events.OrderEvents;
import com.onward.common.events.OrderEvents.OrderPlaced;
import com.onward.common.events.QueueConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.sqs.SqsClient;

import java.util.Map;

/**
 * Consumes OrderPlaced and creates an OPEN delivery that riders can see. The customer ID in the event is
 * deliberately not copied. Receiving the same order twice does nothing the second time.
 */
public class CreateDelivery implements RequestHandler<SQSEvent, SQSBatchResponse> {

    private static final Logger LOG = LoggerFactory.getLogger(CreateDelivery.class);

    private final DynamoDbClient db = DynamoDbClient.builder().httpClient(Aws.HTTP).build();
    private final String table = Aws.env("DELIVERIES_TABLE");
    private final QueueConsumer consumer = new QueueConsumer(
            SqsClient.builder().httpClient(Aws.HTTP).build(), Aws.env("DEAD_LETTER_QUEUE_URL"), this::createDelivery);

    @Override
    public SQSBatchResponse handleRequest(SQSEvent event, Context context) {
        return consumer.handle(event, context);
    }

    private void createDelivery(EventEnvelope envelope) {
        if (!OrderEvents.ORDER_PLACED.equals(envelope.detailType())) {
            throw new MalformedEvent("Unexpected event type " + envelope.detailType());
        }
        OrderPlaced order = envelope.detailAs(OrderPlaced.class);
        AttributeValue items = AttributeValue.fromL(order.items().stream()
                .map(i -> AttributeValue.fromM(Map.of(
                        "name", AttributeValue.fromS(i.name()),
                        "quantity", AttributeValue.fromN(i.quantity().toString()))))
                .toList());
        try {
            db.putItem(b -> b.tableName(table)
                    .item(DeliveryRecords.openDelivery(order.orderId(), items, order.address(), order.placedAt()))
                    .conditionExpression("attribute_not_exists(orderId)"));
            LOG.info("Delivery opened for order {}", order.orderId());
        } catch (ConditionalCheckFailedException e) {
            LOG.info("Delivery for order {} already exists; duplicate ignored", order.orderId());
        }
    }
}
