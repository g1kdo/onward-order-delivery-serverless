package com.onward.common;

import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;

/** One lightweight HTTP client for all AWS SDK clients (fast start, fits SnapStart). */
public final class Aws {

    public static final SdkHttpClient HTTP = UrlConnectionHttpClient.builder().build();

    private Aws() {
    }

    /** Reads a required environment variable set by the SAM template. */
    public static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing environment variable " + name);
        }
        return value;
    }
}
