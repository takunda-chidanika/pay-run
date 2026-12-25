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
        Provider provider) {

    public record Provider(
            String baseUrl,
            Duration connectTimeout,
            Duration readTimeout,
            int maxConnections,
            int maxAttempts,
            Duration retryDelay) {
    }
}
