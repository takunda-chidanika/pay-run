package com.payrun.api.provider;

import com.payrun.api.PayRunProperties;
import com.payrun.api.ledger.Payment;
import java.math.BigDecimal;
import java.util.concurrent.Semaphore;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.http.MediaType;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Sends one payment, once. Retrying is the caller's job, because each attempt must be
 * saved before it is made.
 *
 * <p>Uses Apache HttpClient because it does the I/O on the calling thread. The JDK client
 * would add its own unnamed thread pool, which would blur every thread count and thread
 * dump we take later.
 */
@Component
public class ProviderClient implements DisposableBean {

    private record PaymentRequest(String recipient, BigDecimal amount) {
    }

    /** One slot at the provider. Closing it gives the slot back. */
    public interface Permit extends AutoCloseable {

        @Override
        void close();
    }

    private final Semaphore permits;
    private final CloseableHttpClient http;
    private final RestClient rest;

    public ProviderClient(PayRunProperties properties) {
        PayRunProperties.Provider config = properties.provider();
        this.permits = new Semaphore(config.maxInFlight());
        // The default of 5 connections per host would silently cap every engine at 5 calls in flight.
        var connections = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal(config.maxConnections())
                .setMaxConnPerRoute(config.maxConnections())
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.of(config.connectTimeout()))
                        .build())
                .build();
        this.http = HttpClients.custom()
                .setConnectionManager(connections)
                // It would otherwise retry 429 and 503 by itself, hiding attempts from our records.
                .disableAutomaticRetries()
                .build();
        var factory = new HttpComponentsClientHttpRequestFactory(http);
        factory.setReadTimeout(config.readTimeout());
        this.rest = RestClient.builder().baseUrl(config.baseUrl()).requestFactory(factory).build();
    }

    /**
     * Waits until the provider has room. This is separate from {@link #send} because SENT
     * must be saved between the two: a payment still waiting here has not been sent.
     */
    public Permit acquirePermit() throws InterruptedException {
        permits.acquire();
        return permits::release;
    }

    /** Call only while holding a permit. */
    public ProviderResult send(Payment payment) {
        try {
            return rest.post()
                    .uri("/payments")
                    .header("Idempotency-Key", payment.idempotencyKey().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new PaymentRequest(payment.recipient(), payment.amount()))
                    .exchange((request, response) -> switch (response.getStatusCode().value()) {
                        case 200 -> new ProviderResult.Paid();
                        case 422 -> new ProviderResult.Declined("Declined by provider");
                        case 429 -> new ProviderResult.Busy();
                        default -> new ProviderResult.Unknown("Provider answered " + response.getStatusCode().value());
                    });
        } catch (RestClientException e) {
            // Even a refused connection lands here. Treating it as unknown is safe, only slower.
            return new ProviderResult.Unknown("No answer: " + e.getMostSpecificCause().getMessage());
        }
    }

    @Override
    public void destroy() throws Exception {
        http.close();
    }
}
