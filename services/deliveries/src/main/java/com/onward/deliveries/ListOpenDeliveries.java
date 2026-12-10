package com.onward.deliveries;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.onward.common.Api;
import com.onward.common.Aws;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.util.Map;

/** GET /deliveries (riders only). Open deliveries, oldest first: items and address only, no customer identity. */
public class ListOpenDeliveries implements RequestHandler<APIGatewayV2HTTPEvent, APIGatewayV2HTTPResponse> {

    private final DynamoDbClient db = DynamoDbClient.builder().httpClient(Aws.HTTP).build();
    private final String table = Aws.env("DELIVERIES_TABLE");

    @Override
    public APIGatewayV2HTTPResponse handleRequest(APIGatewayV2HTTPEvent event, Context context) {
        return Api.handle(event, context, Api.RIDERS, caller -> {
            var result = db.query(b -> b.tableName(table)
                    .indexName("open-deliveries")
                    .keyConditionExpression("#q = :open")
                    .expressionAttributeNames(Map.of("#q", "queue"))
                    .expressionAttributeValues(Map.of(":open", DeliveryRecords.s(DeliveryRecords.OPEN)))
                    .limit(50));
            return Api.json(200, Map.of("deliveries", result.items().stream().map(DeliveryRecords::toRiderView).toList()));
        });
    }
}
