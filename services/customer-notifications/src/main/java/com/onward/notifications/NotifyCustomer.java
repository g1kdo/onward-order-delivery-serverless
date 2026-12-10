package com.onward.notifications;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.onward.common.Aws;
import com.onward.common.events.EventEnvelope;
import com.onward.common.events.MalformedEvent;
import com.onward.common.events.OrderEvents;
import com.onward.common.events.OrderEvents.OrderDelivered;
import com.onward.common.events.OrderEvents.OrderPlaced;
import com.onward.common.events.QueueConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.lambda.powertools.idempotency.Idempotency;
import software.amazon.lambda.powertools.idempotency.IdempotencyConfig;
import software.amazon.lambda.powertools.idempotency.persistence.dynamodb.DynamoDBPersistenceStore;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Consumes OrderPlaced (remembers which customer owns the order) and OrderDelivered (emails that one customer).
 * The email is sent at most once per order: the idempotency record orderId#OrderDelivered is written first.
 */
public class NotifyCustomer implements RequestHandler<SQSEvent, SQSBatchResponse> {

    private static final Logger LOG = LoggerFactory.getLogger(NotifyCustomer.class);

    private final DynamoDbClient db = DynamoDbClient.builder().httpClient(Aws.HTTP).build();
    private final String table = Aws.env("ALERTS_TABLE");
    private final DeliveryEmail email = new DeliveryEmail(Aws.env("USER_POOL_ID"), Aws.env("SENDER_EMAIL"));
    private final QueueConsumer consumer;

    public NotifyCustomer() {
        Idempotency.config()
                .withPersistenceStore(DynamoDBPersistenceStore.builder().withTableName(table).withDynamoDbClient(db).build())
                .withConfig(IdempotencyConfig.builder().withExpiration(Duration.ofDays(30)).build())
                .configure();
        consumer = new QueueConsumer(SqsClient.builder().httpClient(Aws.HTTP).build(),
                Aws.env("DEAD_LETTER_QUEUE_URL"), this::route);
    }

    @Override
    public SQSBatchResponse handleRequest(SQSEvent event, Context context) {
        Idempotency.registerLambdaContext(context);
        return consumer.handle(event, context);
    }

    private void route(EventEnvelope envelope) {
        switch (envelope.detailType()) {
            case OrderEvents.ORDER_PLACED -> remember(envelope.detailAs(OrderPlaced.class));
            case OrderEvents.ORDER_DELIVERED -> {
                OrderDelivered delivered = envelope.detailAs(OrderDelivered.class);
                Idempotency.makeIdempotent(delivered.orderId() + "#" + OrderEvents.ORDER_DELIVERED,
                        () -> notifyOwner(delivered), String.class);
            }
            default -> throw new MalformedEvent("Unexpected event type " + envelope.detailType());
        }
    }

    /** Writing the same mapping twice changes nothing, so OrderPlaced needs no idempotency record. */
    private void remember(OrderPlaced order) {
        String summary = order.items().stream().map(i -> i.quantity() + " x " + i.name()).collect(Collectors.joining(", "));
        db.putItem(b -> b.tableName(table).item(Map.of(
                "id", AttributeValue.fromS("order#" + order.orderId()),
                "customerId", AttributeValue.fromS(order.customerId()),
                "summary", AttributeValue.fromS(summary),
                "expiration", AttributeValue.fromN(Long.toString(Instant.now().plus(Duration.ofDays(90)).getEpochSecond())))));
        LOG.info("Remembered owner of order {}", order.orderId());
    }

    private String notifyOwner(OrderDelivered delivered) {
        Map<String, AttributeValue> owner = db.getItem(b -> b.tableName(table).consistentRead(true)
                .key(Map.of("id", AttributeValue.fromS("order#" + delivered.orderId())))).item();
        if (owner == null || owner.isEmpty()) {
            // OrderPlaced not processed yet (events are not ordered): fail so SQS retries later
            throw new IllegalStateException("Owner of order " + delivered.orderId() + " not known yet");
        }
        String messageId = email.send(owner.get("customerId").s(), delivered, owner.get("summary").s());
        LOG.info("Customer emailed for delivered order {} (SES message {})", delivered.orderId(), messageId);
        return messageId;
    }
}
