package com.onward.orders;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.onward.common.Api;
import com.onward.common.Aws;
import com.onward.common.InputValidator;
import com.onward.common.events.OrderEvents.Item;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * POST /orders (customers only). Saves the order and returns 201. That is all it does: announcing the order
 * is done by the table's stream, so taking orders never depends on riders, email or deliveries.
 */
public class CreateOrder implements RequestHandler<APIGatewayV2HTTPEvent, APIGatewayV2HTTPResponse> {

    private static final Logger LOG = LoggerFactory.getLogger(CreateOrder.class);

    /** What a customer may send. Anything else (extra fields, wrong types, too long) is a 400. */
    public record Request(
            @NotNull @Size(min = 1, max = 20, message = "must have between 1 and 20 items")
            List<@Valid @NotNull Item> items,
            @NotBlank @Size(min = 5, max = 200, message = "must be 5 to 200 characters")
            @Pattern(regexp = "^[^\\p{Cntrl}<>]*$", message = "contains characters that are not allowed")
            String address) {
    }

    private final DynamoDbClient db = DynamoDbClient.builder().httpClient(Aws.HTTP).build();
    private final String table = Aws.env("ORDERS_TABLE");

    @Override
    public APIGatewayV2HTTPResponse handleRequest(APIGatewayV2HTTPEvent event, Context context) {
        return Api.handle(event, context, Api.CUSTOMERS, caller -> {
            Request request = InputValidator.parse(Api.body(event), Request.class);
            String orderId = UUID.randomUUID().toString();
            String now = Instant.now().toString();
            db.putItem(b -> b.tableName(table)
                    .item(OrderRecords.toItem(orderId, caller.userId(), request.items(), request.address().strip(), now))
                    .conditionExpression("attribute_not_exists(orderId)"));
            LOG.info("Order {} saved with {} items", orderId, request.items().size());
            return Api.json(201, Map.of("orderId", orderId, "status", OrderRecords.WAITING, "createdAt", now));
        });
    }

}
