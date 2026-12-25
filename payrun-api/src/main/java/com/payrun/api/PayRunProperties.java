package com.payrun.api;

import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("payrun")
public record PayRunProperties(
        long accountId,
        int queueCapacity,
        int feederPageSize,
        BigDecimal maxPaymentAmount,
        RawThreads rawThreads,
        Provider provider) {

    public record RawThreads(int workers) {
    }

    public record Provider(
            String baseUrl,
            Duration connectTimeout,
            Duration readTimeout,
            int maxConnections,
            int maxInFlight,
            int maxAttempts,
            Duration retryDelay) {
    }
}
