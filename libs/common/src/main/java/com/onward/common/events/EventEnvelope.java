package com.onward.common.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.onward.common.ApiError;
import com.onward.common.InputValidator;
import com.onward.common.Json;

/**
 * The EventBridge envelope that arrives in each SQS message body. Only the fields we use are read;
 * the envelope is written by EventBridge, the detail by our own relays, and both are checked.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventEnvelope(
        @JsonProperty("id") String id,
        @JsonProperty("detail-type") String detailType,
        @JsonProperty("source") String source,
        @JsonProperty("detail") JsonNode detail) {

    /** Parses an SQS body; throws {@link MalformedEvent} if it is not an event we understand. */
    public static EventEnvelope parse(String body) {
        try {
            EventEnvelope envelope = Json.MAPPER.readValue(body, EventEnvelope.class);
            if (envelope == null || envelope.detailType() == null || envelope.detail() == null) {
                throw new MalformedEvent("Missing detail-type or detail");
            }
            return envelope;
        } catch (JsonProcessingException e) {
            throw new MalformedEvent("Body is not an EventBridge event");
        }
    }

    /** Reads and validates the detail as the given schema. */
    public <T> T detailAs(Class<T> type) {
        try {
            return InputValidator.check(Json.MAPPER.treeToValue(detail, type));
        } catch (JsonProcessingException e) {
            throw new MalformedEvent(detailType + " detail does not match its schema");
        } catch (ApiError e) {
            throw new MalformedEvent(detailType + " detail is invalid: " + e.fieldErrors().keySet());
        }
    }
}
