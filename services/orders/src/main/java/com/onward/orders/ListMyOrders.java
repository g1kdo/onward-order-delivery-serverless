package com.onward.orders;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.onward.common.Api;
import com.onward.common.Aws;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.util.Map;

/** GET /orders (customers only). Returns the caller's 50 most recent orders; the user ID comes from the token. */
public class ListMyOrders implements RequestHandler<APIGatewayV2HTTPEvent, APIGatewayV2HTTPResponse> {

    private final DynamoDbClient db = DynamoDbClient.builder().httpClient(Aws.HTTP).build();
    private final String table = Aws.env("ORDERS_TABLE");

    @Override
    public APIGatewayV2HTTPResponse handleRequest(APIGatewayV2HTTPEvent event, Context context) {
        return Api.handle(event, context, Api.CUSTOMERS, caller -> {
            var result = db.query(b -> b.tableName(table)
                    .indexName("by-customer")
                    .keyConditionExpression("customerId = :me")
                    .expressionAttributeValues(Map.of(":me", OrderRecords.s(caller.userId())))
                    .scanIndexForward(false)
                    .limit(50));
            return Api.json(200, Map.of("orders", result.items().stream().map(OrderRecords::toView).toList()));
        });
    }
}
