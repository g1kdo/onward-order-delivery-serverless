package com.onward.common.events;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import software.amazon.lambda.powertools.batch.BatchMessageHandlerBuilder;
import software.amazon.lambda.powertools.batch.handler.BatchMessageHandler;
import software.amazon.lambda.powertools.logging.PowertoolsLogging;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Processes one SQS batch of bus events with partial batch failures:
 * - a message that throws is reported failed and retried alone (up to 5 times, then the DLQ);
 * - a malformed message is moved to the DLQ at once with a failureReason, and the rest of the batch carries on.
 */
public final class QueueConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(QueueConsumer.class);

    private final BatchMessageHandler<SQSEvent, SQSBatchResponse> batch;
    private final SqsClient sqs;
    private final String deadLetterQueueUrl;

    public QueueConsumer(SqsClient sqs, String deadLetterQueueUrl, Consumer<EventEnvelope> work) {
        this.sqs = sqs;
        this.deadLetterQueueUrl = deadLetterQueueUrl;
        this.batch = new BatchMessageHandlerBuilder()
                .withSqsBatchHandler()
                .buildWithRawMessageHandler(message -> process(message, work));
    }

    public SQSBatchResponse handle(SQSEvent event, Context context) {
        return PowertoolsLogging.withLogging(context, () -> batch.processBatch(event, context));
    }

    private void process(SQSEvent.SQSMessage message, Consumer<EventEnvelope> work) {
        try {
            EventEnvelope envelope = EventEnvelope.parse(message.getBody());
            LOG.info("Processing {} event {}", envelope.detailType(), envelope.id());
            work.accept(envelope);
        } catch (MalformedEvent e) {
            park(message, e.getMessage());
        }
    }

    private void park(SQSEvent.SQSMessage message, String reason) {
        LOG.warn("Parking malformed message {}: {}", message.getMessageId(), reason);
        sqs.sendMessage(b -> b.queueUrl(deadLetterQueueUrl)
                .messageBody(message.getBody())
                .messageAttributes(Map.of("failureReason",
                        MessageAttributeValue.builder().dataType("String").stringValue(reason).build())));
    }
}
