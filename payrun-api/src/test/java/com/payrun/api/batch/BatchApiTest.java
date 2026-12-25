package com.payrun.api.batch;

import static com.payrun.api.FakeProvider.Reply.DECLINE;
import static com.payrun.api.FakeProvider.Reply.HANG;
import static com.payrun.api.FakeProvider.Reply.PAY_THEN_HANG;
import static com.payrun.api.FakeProvider.Reply.PAY_WHEN_RELEASED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.payrun.api.IntegrationTest;
import com.payrun.api.batch.BatchRepository.BatchView;
import com.payrun.api.ledger.PaymentStatus;
import com.payrun.api.ledger.Reconciliation;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

class BatchApiTest extends IntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    BatchRepository batches;

    RestClient api;

    @BeforeEach
    void client() {
        api = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

    @Test
    void aMixedBatchReconcilesWithOurLedgerAndTheProvider() {
        provider.script("263772000002", DECLINE);
        provider.script("263772000003", PAY_THEN_HANG);
        provider.script("263772000004", HANG, HANG, HANG);
        var paidBefore = provider.paidTotal();

        long id = upload("""
                recipient,amount
                263772000001,10.10
                263772000002,20.20
                263772000003,30.30
                263772000004,40.40
                263772000001,10.10
                not-a-number,50.50
                263772000005,60.60
                263772000006,70.70
                """);
        BatchView batch = awaitStatus(id, BatchStatus.COMPLETED);

        assertThat(batch.total()).isEqualTo(8);
        assertThat(batch.payments()).isEqualTo(Map.of(
                PaymentStatus.SUCCEEDED, 4, PaymentStatus.FAILED, 3, PaymentStatus.UNKNOWN, 1));

        Reconciliation result = api.get().uri("/api/batches/{id}/reconciliation", id)
                .retrieve().body(Reconciliation.class);
        assertThat(result.balanced()).isTrue();
        assertThat(result.account().succeeded()).isEqualByComparingTo("171.70");
        assertThat(result.account().reserved()).isEqualByComparingTo("40.40");
        assertThat(provider.paidTotal().subtract(paidBefore)).isEqualByComparingTo("171.70");
    }

    @Test
    void cancelFinishesThePaymentInFlightAndLeavesTheRestPending() throws Exception {
        provider.script("263773000001", PAY_WHEN_RELEASED);
        long id = upload("""
                recipient,amount
                263773000001,10.00
                263773000002,10.00
                263773000003,10.00
                263773000004,10.00
                263773000005,10.00
                263773000006,10.00
                """);
        assertThat(provider.gatedCallArrived.await(10, TimeUnit.SECONDS)).isTrue();

        assertThat(cancel(id)).isEqualTo(202);
        provider.release.countDown();
        BatchView batch = awaitStatus(id, BatchStatus.CANCELLED);

        assertThat(batch.payments()).isEqualTo(Map.of(PaymentStatus.SUCCEEDED, 1, PaymentStatus.PENDING, 5));
        assertThat(reconcile(id).balanced()).isTrue();

        // The feeder was blocked on a full queue. The next batch proves its thread was freed.
        long next = upload("recipient,amount\n263773000007,10.00\n");
        awaitStatus(next, BatchStatus.COMPLETED);
        await().untilAsserted(() -> assertThat(cancel(next)).isEqualTo(409));
    }

    @Test
    void aMalformedFileSavesNothingAndNamesTheLines() {
        ResponseEntity<String> response = post("""
                recipient,amount
                263774000001,10.00
                263774000002,1e5
                263774000003
                263774000004,10.001
                263774000005,0.00
                """, "sequential");

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).contains("Line 3", "Line 4", "Line 5", "Line 6").doesNotContain("Line 2");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM batch", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment", Integer.class)).isZero();
    }

    @Test
    void rejectsUnknownEnginesAndBatches() {
        assertThat(post("recipient,amount\n263774000001,10.00\n", "warp").getStatusCode().value()).isEqualTo(400);
        assertThat(api.get().uri("/api/batches/999999").retrieve().toBodilessEntity().getStatusCode().value())
                .isEqualTo(404);
    }

    private long upload(String csv) {
        ResponseEntity<String> response = post(csv, "sequential");
        assertThat(response.getStatusCode().value()).isEqualTo(202);
        String location = response.getHeaders().getLocation().toString();
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    private ResponseEntity<String> post(String csv, String engine) {
        var form = new LinkedMultiValueMap<String, Object>();
        form.add("file", new ByteArrayResource(csv.getBytes()) {
            @Override
            public String getFilename() {
                return "payments.csv";
            }
        });
        return api.post().uri("/api/batches?engine={engine}", engine)
                .contentType(MediaType.MULTIPART_FORM_DATA).body(form).retrieve().toEntity(String.class);
    }

    private int cancel(long id) {
        return api.post().uri("/api/batches/{id}/cancel", id).retrieve().toBodilessEntity().getStatusCode().value();
    }

    private BatchView awaitStatus(long id, BatchStatus expected) {
        return await().atMost(Duration.ofSeconds(20))
                .until(() -> batches.find(id).orElseThrow(), batch -> batch.status() == expected);
    }
}
