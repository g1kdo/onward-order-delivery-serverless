package com.onward.deliveries;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.onward.common.Api;
import com.onward.common.ApiError;
import com.onward.common.Aws;
import com.onward.common.InputValidator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * POST /deliveries/{orderId}/photo-upload (riders only). Starts an S3 multipart upload and returns one
 * presigned URL per 5 MB part (valid 10 minutes). The photo bytes go from the browser straight to S3.
 */
public class StartPhotoUpload implements RequestHandler<APIGatewayV2HTTPEvent, APIGatewayV2HTTPResponse> {

    private static final Logger LOG = LoggerFactory.getLogger(StartPhotoUpload.class);

    public record Request(
            @NotBlank String contentType,
            @NotNull @Min(1) @Max(PhotoRules.MAX_BYTES) Long sizeBytes) {
    }

    private final DynamoDbClient db = DynamoDbClient.builder().httpClient(Aws.HTTP).build();
    private final S3Client s3 = S3Client.builder().httpClient(Aws.HTTP).build();
    private final S3Presigner presigner = S3Presigner.create();
    private final String table = Aws.env("DELIVERIES_TABLE");
    private final String bucket = Aws.env("PHOTO_BUCKET");

    @Override
    public APIGatewayV2HTTPResponse handleRequest(APIGatewayV2HTTPEvent event, Context context) {
        return Api.handle(event, context, Api.RIDERS, caller -> {
            String orderId = Api.uuidPathParameter(event, "orderId");
            Request request = InputValidator.parse(Api.body(event), Request.class);
            String extension = PhotoRules.extensionFor(request.contentType())
                    .orElseThrow(() -> ApiError.badRequest("Request is not valid",
                            Map.of("contentType", "must be image/jpeg or image/png")));
            DeliveryRecords.requireOpen(db, table, orderId);

            String key = PhotoRules.keyFor(orderId, UUID.randomUUID().toString(), extension);
            String uploadId = s3.createMultipartUpload(b -> b.bucket(bucket).key(key)
                    .contentType(request.contentType())).uploadId();
            int parts = PhotoRules.partCount(request.sizeBytes());
            List<Map<String, Object>> urls = IntStream.rangeClosed(1, parts)
                    .mapToObj(n -> Map.<String, Object>of("partNumber", n, "url", presign(key, uploadId, n)))
                    .toList();
            LOG.info("Photo upload started for order {} in {} parts", orderId, parts);
            return Api.json(200, Map.of("uploadId", uploadId, "key", key, "partSize", PhotoRules.PART_BYTES,
                    "expiresInSeconds", PhotoRules.URL_MINUTES * 60, "parts", urls));
        });
    }

    private String presign(String key, String uploadId, int partNumber) {
        return presigner.presignUploadPart(p -> p
                .signatureDuration(Duration.ofMinutes(PhotoRules.URL_MINUTES))
                .uploadPartRequest(u -> u.bucket(bucket).key(key).uploadId(uploadId).partNumber(partNumber)))
                .url().toString();
    }
}
