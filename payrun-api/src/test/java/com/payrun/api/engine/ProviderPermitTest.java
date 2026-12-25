package com.payrun.api.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.payrun.api.FakeProvider.Gate;
import com.payrun.api.IntegrationTest;
import com.payrun.api.batch.BatchStatus;
import com.payrun.api.ledger.PaymentStatus;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Four workers, two permits. */
@TestPropertySource(properties = {"payrun.provider.max-in-flight=2", "payrun.provider.read-timeout=20s"})
class ProviderPermitTest extends IntegrationTest {

    @Test
    void aPaymentWaitingForAPermitIsReservedNotSent() {
        Gate gate = provider.gate(2, List.of("263773000001", "263773000002", "263773000003", "263773000004"));
        long id = upload("""
                recipient,amount
                263773000001,10.00
                263773000002,10.00
                263773000003,10.00
                263773000004,10.00
                """, "raw-threads");

        await().untilAsserted(() -> assertThat(batches.find(id).orElseThrow().payments())
                .isEqualTo(Map.of(PaymentStatus.SENT, 2, PaymentStatus.RESERVED, 2)));
        gate.released().countDown();

        awaitStatus(id, BatchStatus.COMPLETED);
        assertThat(provider.maxInFlight()).isEqualTo(2);
        assertThat(reconcile(id).balanced()).isTrue();
    }
}
