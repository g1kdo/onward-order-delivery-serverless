package com.onward.deliveries;

import java.util.Map;
import java.util.Optional;

/**
 * What a delivery photo may be. The server decides the S3 key and the number of parts;
 * the browser's file name and any key it sends back are never trusted.
 */
final class PhotoRules {

    static final long MAX_BYTES = 25L * 1024 * 1024;
    static final long PART_BYTES = 5L * 1024 * 1024; // S3's minimum for every part except the last
    static final int MAX_PARTS = (int) ((MAX_BYTES + PART_BYTES - 1) / PART_BYTES);
    static final int URL_MINUTES = 10;

    private static final Map<String, String> EXTENSIONS = Map.of("image/jpeg", "jpg", "image/png", "png");

    private PhotoRules() {
    }

    static Optional<String> extensionFor(String contentType) {
        return Optional.ofNullable(contentType == null ? null : EXTENSIONS.get(contentType));
    }

    static boolean allowedType(String contentType) {
        return extensionFor(contentType).isPresent();
    }

    static int partCount(long sizeBytes) {
        if (sizeBytes < 1 || sizeBytes > MAX_BYTES) {
            throw new IllegalArgumentException("Size out of range");
        }
        return (int) ((sizeBytes + PART_BYTES - 1) / PART_BYTES);
    }

    static String prefixFor(String orderId) {
        return "deliveries/" + orderId + "/";
    }

    static String keyFor(String orderId, String uploadName, String extension) {
        return prefixFor(orderId) + uploadName + "." + extension;
    }

    /** A key sent back by the browser must be one we could have issued for this order. */
    static boolean keyBelongsTo(String orderId, String key) {
        return key != null
                && key.matches("^deliveries/[0-9a-f-]{36}/[0-9a-f-]{36}\\.(jpg|png)$")
                && key.startsWith(prefixFor(orderId));
    }
}
