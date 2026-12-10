package com.onward.orders;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.onward.common.Aws;
import com.onward.common.events.EventEnvelope;
import com.onward.common.events.MalformedEvent;
import com.onward.common.events.OrderEvents;
import com.onward.common.events.OrderEvents.OrderDelivered;
import com.onward.common.events.QueueConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.ReturnValuesOnConditionCheckFailure;
import software.amazon.awssdk.services.sqs.SqsClient;

import java.util.Map;

/**
 * Consumes OrderDelivered from the orders queue and sets the order to DELIVERED, so the customer sees it.
 * Safe to receive twice: the second time the condition finds it already delivered and does nothing.
 */
public class MarkOrderDelivered implements RequestHandler<SQSEvent, SQSBatchResponse> {

    private static final Logger LOG = LoggerFactory.getLogger(MarkOrderDelivered.class);

    private final DynamoDbClient db = DynamoDbClient.builder().httpClient(Aws.HTTP).build();
    private final String table = Aws.env("ORDERS_TABLE");
    private final QueueConsumer consumer = new QueueConsumer(
            SqsClient.builder().httpClient(Aws.HTTP).build(), Aws.env("DEAD_LETTER_QUEUE_URL"), this::markDelivered);

    @Override
    public SQSBatchResponse handleRequest(SQSEvent event, Context context) {
        return consumer.handle(event, context);
    }

    private void markDelivered(EventEnvelope envelope) {
        if (!OrderEvents.ORDER_DELIVERED.equals(envelope.detailType())) {
            throw new MalformedEvent("Unexpected event type " + envelope.detailType());
        }
        OrderDelivered delivered = envelope.detailAs(OrderDelivered.class);
        try {
            db.updateItem(b -> b.tableName(table)
                    .key(Map.of("orderId", OrderRecords.s(delivered.orderId())))
                    .updateExpression("SET #status = :delivered, deliveredAt = :at")
                    .conditionExpression("attribute_exists(orderId) AND #status <> :delivered")
                    .expressionAttributeNames(Map.of("#status", "status"))
                    .expressionAttributeValues(Map.of(
                            ":delivered", OrderRecords.s(OrderRecords.DELIVERED),
                            ":at", OrderRecords.s(delivered.deliveredAt())))
                    .returnValuesOnConditionCheckFailure(ReturnValuesOnConditionCheckFailure.ALL_OLD));
            LOG.info("Order {} marked delivered", delivered.orderId());
        } catch (ConditionalCheckFailedException e) {
            if (!e.hasItem()) {
                throw new IllegalStateException("Order " + delivered.orderId() + " not found yet; will retry");
            }
            LOG.info("Order {} was already delivered; duplicate ignored", delivered.orderId());
        }
    }
}
