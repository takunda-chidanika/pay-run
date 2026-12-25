package com.payrun.api.engine;

import static com.payrun.api.FakeProvider.Reply.DECLINE;
import static com.payrun.api.FakeProvider.Reply.HANG;
import static com.payrun.api.FakeProvider.Reply.PAY_THEN_HANG;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;

import com.payrun.api.FakeProvider.Gate;
import com.payrun.api.IntegrationTest;
import com.payrun.api.batch.BatchRepository.BatchView;
import com.payrun.api.batch.BatchStatus;
import com.payrun.api.check.PaymentChecks;
import com.payrun.api.ledger.PaymentStatus;
import com.payrun.api.ledger.Reconciliation;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** What every engine must do, however it uses threads. */
class EngineContractTest extends IntegrationTest {

    static final List<String> ENGINES = List.of("sequential", "raw-threads");
    private static final int MAX_WORKERS = 4;
    private static int nextRecipient = 72_000_000;

    @Autowired
    List<PaymentEngine> engines;

    @MockitoSpyBean
    PaymentChecks checks;

    @Test
    void everyEngineIsTested() {
        assertThat(engines).extracting(PaymentEngine::name).containsExactlyInAnyOrderElementsOf(ENGINES);
    }

    @AfterEach
    void noWorkerIsLeftBehind() {
        await().untilAsserted(() -> assertThat(Thread.getAllStackTraces().keySet())
                .extracting(Thread::getName)
                .filteredOn(name -> name.startsWith("payrun-"))
                .isSubsetOf("payrun-batch-runner", "payrun-feeder"));
    }

    @ParameterizedTest
    @FieldSource("ENGINES")
    void aMixedBatchReconcilesWithOurLedgerAndTheProvider(String engine) {
        List<String> people = recipients(20);
        provider.script(people.get(1), DECLINE);
        provider.script(people.get(2), PAY_THEN_HANG);
        provider.script(people.get(3), HANG, HANG, HANG);
        var paidBefore = provider.paidTotal();

        String extraRows = people.get(0) + ",10.10\nnot-a-number,10.10\n"; // a duplicate and a bad recipient
        long id = upload(csv(people, "10.10") + extraRows, engine);
        BatchView batch = awaitStatus(id, BatchStatus.COMPLETED);

        assertThat(batch.total()).isEqualTo(22);
        assertThat(batch.payments()).isEqualTo(Map.of(
                PaymentStatus.SUCCEEDED, 18, PaymentStatus.FAILED, 3, PaymentStatus.UNKNOWN, 1));
        Reconciliation result = api.get().uri("/api/batches/{id}/reconciliation", id)
                .retrieve().body(Reconciliation.class);
        assertThat(result.balanced()).isTrue();
        assertThat(result.account().succeeded()).isEqualByComparingTo("181.80");
        assertThat(result.account().reserved()).isEqualByComparingTo("10.10");
        assertThat(provider.paidTotal().subtract(paidBefore)).isEqualByComparingTo("181.80");
    }

    @ParameterizedTest
    @FieldSource("ENGINES")
    void cancelFinishesPaymentsInFlightAndLeavesTheRestPending(String engine) throws Exception {
        List<String> people = recipients(20);
        Gate gate = provider.gate(1, people);
        long id = upload(csv(people, "10.00"), engine);
        assertThat(gate.arrived().await(10, TimeUnit.SECONDS)).isTrue();

        assertThat(cancel(id)).isEqualTo(202);
        gate.released().countDown();
        Map<PaymentStatus, Integer> payments = awaitStatus(id, BatchStatus.CANCELLED).payments();

        assertThat(payments).containsOnlyKeys(PaymentStatus.SUCCEEDED, PaymentStatus.PENDING);
        assertThat(payments.get(PaymentStatus.SUCCEEDED)).isBetween(1, MAX_WORKERS);
        assertThat(payments.get(PaymentStatus.SUCCEEDED) + payments.get(PaymentStatus.PENDING)).isEqualTo(20);
        assertThat(reconcile(id).balanced()).isTrue();
        theNextBatchStillRuns(engine);
    }

    @ParameterizedTest
    @FieldSource("ENGINES")
    void oneCrashedWorkerFailsTheBatch(String engine) {
        List<String> people = recipients(20);
        String unlucky = people.get(5);
        doThrow(new IllegalStateException("Simulated crash"))
                .when(checks).check(argThat(payment -> payment != null && payment.recipient().equals(unlucky)));

        long id = upload(csv(people, "10.00"), engine);
        Map<PaymentStatus, Integer> payments = awaitStatus(id, BatchStatus.FAILED).payments();

        // Payments that were in flight are finished, not abandoned halfway.
        assertThat(payments).containsOnlyKeys(PaymentStatus.SUCCEEDED, PaymentStatus.PENDING);
        assertThat(reconcile(id).balanced()).isTrue();
        theNextBatchStillRuns(engine);
    }

    /** The feeder may have been blocked on a full queue. This proves its thread was freed. */
    private void theNextBatchStillRuns(String engine) {
        long next = upload(csv(recipients(1), "10.00"), engine);
        awaitStatus(next, BatchStatus.COMPLETED);
        await().untilAsserted(() -> assertThat(cancel(next)).isEqualTo(409));
    }

    private static List<String> recipients(int count) {
        return IntStream.range(0, count).mapToObj(i -> "2637" + nextRecipient++).toList();
    }

    private static String csv(List<String> recipients, String amount) {
        var csv = new StringBuilder("recipient,amount\n");
        recipients.forEach(recipient -> csv.append(recipient).append(',').append(amount).append('\n'));
        return csv.toString();
    }
}
