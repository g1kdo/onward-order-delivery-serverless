package com.onward.notifications;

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
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.lambda.powertools.idempotency.Idempotency;
import software.amazon.lambda.powertools.idempotency.IdempotencyConfig;
import software.amazon.lambda.powertools.idempotency.persistence.dynamodb.DynamoDBPersistenceStore;

import java.time.Duration;
import java.util.stream.Collectors;

/**
 * Consumes OrderPlaced and publishes once to the riders' topic, so every rider gets one email per order.
 * The idempotency record (key orderId#OrderPlaced) is written before publishing: a retry or a replay is skipped.
 */
public class NotifyRiders implements RequestHandler<SQSEvent, SQSBatchResponse> {

    private static final Logger LOG = LoggerFactory.getLogger(NotifyRiders.class);

    private final SnsClient sns = SnsClient.builder().httpClient(Aws.HTTP).build();
    private final String topicArn = Aws.env("RIDERS_TOPIC_ARN");
    private final QueueConsumer consumer;

    public NotifyRiders() {
        Idempotency.config()
                .withPersistenceStore(DynamoDBPersistenceStore.builder()
                        .withTableName(Aws.env("IDEMPOTENCY_TABLE"))
                        .withDynamoDbClient(DynamoDbClient.builder().httpClient(Aws.HTTP).build())
                        .build())
                .withConfig(IdempotencyConfig.builder().withExpiration(Duration.ofDays(30)).build())
                .configure();
        consumer = new QueueConsumer(SqsClient.builder().httpClient(Aws.HTTP).build(),
                Aws.env("DEAD_LETTER_QUEUE_URL"), this::notifyRiders);
    }

    @Override
    public SQSBatchResponse handleRequest(SQSEvent event, Context context) {
        Idempotency.registerLambdaContext(context);
        return consumer.handle(event, context);
    }

    private void notifyRiders(EventEnvelope envelope) {
        if (!OrderEvents.ORDER_PLACED.equals(envelope.detailType())) {
            throw new MalformedEvent("Unexpected event type " + envelope.detailType());
        }
        OrderPlaced order = envelope.detailAs(OrderPlaced.class);
        Idempotency.makeIdempotent(order.orderId() + "#" + OrderEvents.ORDER_PLACED, () -> publish(order), String.class);
    }

    private String publish(OrderPlaced order) {
        String messageId = sns.publish(b -> b.topicArn(topicArn)
                .subject("New Onward order to deliver")
                .message(message(order))).messageId();
        LOG.info("Riders notified of order {}", order.orderId());
        return messageId;
    }

    /** Plain text only (email clients do not render it as HTML), so customer-typed text cannot inject markup. */
    static String message(OrderPlaced order) {
        String items = order.items().stream()
                .map(i -> "  - " + i.quantity() + " x " + i.name())
                .collect(Collectors.joining("\n"));
        return "A new order is waiting for a rider.\n\n"
                + "Order: " + order.orderId() + "\n"
                + "Deliver to: " + order.address() + "\n"
                + "Items:\n" + items + "\n\n"
                + "Open the Onward app to see open deliveries.";
    }
}
