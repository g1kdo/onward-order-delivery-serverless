package com.onward.deliveries;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.onward.common.Api;
import com.onward.common.ApiError;
import com.onward.common.Aws;
import com.onward.common.InputValidator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * POST /deliveries/{orderId}/complete (riders only). Finishes the multipart upload, checks the stored file,
 * then marks the delivery DELIVERED only if it is still open. The stream then announces OrderDelivered.
 */
public class CompleteDelivery implements RequestHandler<APIGatewayV2HTTPEvent, APIGatewayV2HTTPResponse> {

    private static final Logger LOG = LoggerFactory.getLogger(CompleteDelivery.class);

    public record Part(@NotNull @Min(1) @Max(PhotoRules.MAX_PARTS) Integer partNumber,
                       @NotBlank @Size(max = 100) String eTag) {
    }

    public record Request(@NotBlank @Size(max = 1024) String uploadId,
                          @NotBlank @Size(max = 200) String key,
                          @NotNull @Size(min = 1, max = PhotoRules.MAX_PARTS) List<@Valid @NotNull Part> parts) {
    }

    private final DynamoDbClient db = DynamoDbClient.builder().httpClient(Aws.HTTP).build();
    private final S3Client s3 = S3Client.builder().httpClient(Aws.HTTP).build();
    private final String table = Aws.env("DELIVERIES_TABLE");
    private final String bucket = Aws.env("PHOTO_BUCKET");

    @Override
    public APIGatewayV2HTTPResponse handleRequest(APIGatewayV2HTTPEvent event, Context context) {
        return Api.handle(event, context, Api.RIDERS, caller -> {
            String orderId = Api.uuidPathParameter(event, "orderId");
            Request request = InputValidator.parse(Api.body(event), Request.class);
            if (!PhotoRules.keyBelongsTo(orderId, request.key())) {
                throw ApiError.badRequest("Request is not valid", Map.of("key", "does not belong to this delivery"));
            }
            DeliveryRecords.requireOpen(db, table, orderId);

            s3.completeMultipartUpload(b -> b.bucket(bucket).key(request.key()).uploadId(request.uploadId())
                    .multipartUpload(m -> m.parts(request.parts().stream()
                            .map(p -> CompletedPart.builder().partNumber(p.partNumber()).eTag(p.eTag()).build())
                            .toList())));
            checkStoredPhoto(request.key());

            String now = Instant.now().toString();
            try {
                db.updateItem(b -> b.tableName(table)
                        .key(Map.of("orderId", DeliveryRecords.s(orderId)))
                        .updateExpression("SET #s = :delivered, photoKey = :key, riderId = :rider, deliveredAt = :now REMOVE #q")
                        .conditionExpression("#s = :open")
                        .expressionAttributeNames(Map.of("#s", "status", "#q", "queue"))
                        .expressionAttributeValues(Map.of(
                                ":delivered", DeliveryRecords.s(DeliveryRecords.DELIVERED),
                                ":open", DeliveryRecords.s(DeliveryRecords.OPEN),
                                ":key", DeliveryRecords.s(request.key()),
                                ":rider", DeliveryRecords.s(caller.userId()),
                                ":now", DeliveryRecords.s(now))));
            } catch (ConditionalCheckFailedException e) {
                throw ApiError.conflict("Delivery is already completed");
            }
            LOG.info("Delivery {} completed with photo", orderId);
            return Api.json(200, Map.of("orderId", orderId, "status", DeliveryRecords.DELIVERED, "deliveredAt", now));
        });
    }

    /** The browser chose the bytes, so check what actually arrived; anything wrong is deleted. */
    private void checkStoredPhoto(String key) {
        HeadObjectResponse head = s3.headObject(b -> b.bucket(bucket).key(key));
        if (head.contentLength() < 1 || head.contentLength() > PhotoRules.MAX_BYTES || !PhotoRules.allowedType(head.contentType())) {
            s3.deleteObject(b -> b.bucket(bucket).key(key));
            throw ApiError.badRequest("Photo is not valid", Map.of("photo", "must be a JPEG or PNG of at most 25 MB"));
        }
    }
}
