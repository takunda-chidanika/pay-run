package com.payrun.provider;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param latency       how long a normal call takes
 * @param failureRate   share of payments declined, 0 to 1
 * @param timeoutRate   share of payments whose first call hangs, 0 to 1
 * @param timeoutDelay  how long a hanging call takes; must exceed the caller's read timeout
 * @param maxConcurrent calls allowed at once before answering 429
 * @param seed          changes which payments fail
 */
@ConfigurationProperties("provider")
public record ProviderProperties(
        Duration latency,
        double failureRate,
        double timeoutRate,
        Duration timeoutDelay,
        int maxConcurrent,
        long seed) {
}
