package com.onward.common.events;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.DynamodbEvent;
import com.amazonaws.services.lambda.runtime.events.StreamsEventResponse;
import com.onward.common.InputValidator;
import com.onward.common.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse;
import software.amazon.lambda.powertools.batch.BatchMessageHandlerBuilder;
import software.amazon.lambda.powertools.batch.handler.BatchMessageHandler;
import software.amazon.lambda.powertools.logging.PowertoolsLogging;

import java.util.Optional;
import java.util.function.Function;

/**
 * Publishes table changes to the bus (change data capture). A saved change stays in the stream until
 * this succeeds; a record that keeps failing is retried, the batch is split, and it ends in the relay DLQ.
 */
public final class StreamRelay {

    private static final Logger LOG = LoggerFactory.getLogger(StreamRelay.class);

    private final BatchMessageHandler<DynamodbEvent, StreamsEventResponse> batch;

    /**
     * @param toEvent turns one stream record into the event to publish, or empty if the change is not an event
     */
    public StreamRelay(EventBridgeClient events, String busName, String source, String detailType,
                       Function<DynamodbEvent.DynamodbStreamRecord, Optional<Object>> toEvent) {
        this.batch = new BatchMessageHandlerBuilder()
                .withDynamoDbBatchHandler()
                .buildWithRawMessageHandler(record -> toEvent.apply(record).ifPresent(detail -> {
                    InputValidator.check(detail); // never publish something consumers would reject
                    PutEventsResponse response = events.putEvents(b -> b.entries(e -> e
                            .eventBusName(busName)
                            .source(source)
                            .detailType(detailType)
                            .detail(Json.write(detail))));
                    if (response.failedEntryCount() > 0) {
                        throw new IllegalStateException("EventBridge rejected the event: "
                                + response.entries().get(0).errorCode());
                    }
                    LOG.info("Published {} for stream record {}", detailType, record.getEventID());
                }));
    }

    public StreamsEventResponse handle(DynamodbEvent event, Context context) {
        return PowertoolsLogging.withLogging(context, () -> batch.processBatch(event, context));
    }
}
