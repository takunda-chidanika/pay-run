package com.payrun.api.engine;

import static com.payrun.api.FakeProvider.Reply.BUSY;
import static com.payrun.api.FakeProvider.Reply.DECLINE;
import static com.payrun.api.FakeProvider.Reply.ERROR;
import static com.payrun.api.FakeProvider.Reply.HANG;
import static com.payrun.api.FakeProvider.Reply.PAY;
import static com.payrun.api.FakeProvider.Reply.PAY_THEN_HANG;
import static org.assertj.core.api.Assertions.assertThat;

import com.payrun.api.FakeProvider.Reply;
import com.payrun.api.IntegrationTest;
import com.payrun.api.ledger.Payment;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

class PaymentProcessorTest extends IntegrationTest {

    private static int nextRecipient = 71_000_000;

    @Autowired
    PaymentProcessor processor;

    static List<Arguments> replies() {
        return List.of(
                // Final status, balance afterwards, provider replies in order
                Arguments.of("SUCCEEDED", "900.00", new Reply[] {PAY}),
                Arguments.of("FAILED", "1000.00", new Reply[] {DECLINE}),
                Arguments.of("SUCCEEDED", "900.00", new Reply[] {PAY_THEN_HANG, PAY}),
                Arguments.of("SUCCEEDED", "900.00", new Reply[] {ERROR, PAY}),
                Arguments.of("SUCCEEDED", "900.00", new Reply[] {BUSY, PAY}),
                Arguments.of("UNKNOWN", "900.00", new Reply[] {HANG, HANG, HANG}),
                // Never accepted, so definitely not paid
                Arguments.of("FAILED", "1000.00", new Reply[] {BUSY, BUSY, BUSY}),
                // The first call may have paid, so "busy" proves nothing
                Arguments.of("UNKNOWN", "900.00", new Reply[] {PAY_THEN_HANG, BUSY, BUSY}));
    }

    @ParameterizedTest
    @MethodSource("replies")
    void settlesAccordingToWhatTheProviderProved(String status, String balance, Reply[] replies) throws Exception {
        long batch = newBatch();
        String recipient = "2637" + nextRecipient++;
        provider.script(recipient, replies);
        Payment payment = newPayment(batch, recipient, "100.00");

        processor.process(payment);

        assertThat(statusOf(payment)).isEqualTo(status);
        assertThat(balance()).isEqualByComparingTo(balance);
        assertThat(reconcile(batch).balanced()).isTrue();
        assertThat(provider.keysFor(recipient))
                .hasSize(replies.length)
                .containsOnly(payment.idempotencyKey().toString());
        assertThat(jdbc.queryForObject("SELECT attempts FROM payment WHERE id = ?", Integer.class, payment.id()))
                .isEqualTo(replies.length);
    }

    @Test
    void failedChecksNeverReachTheProvider() throws Exception {
        long batch = newBatch();
        String recipient = "2637" + nextRecipient++;
        Payment first = newPayment(batch, recipient, "10.00");
        Payment duplicate = newPayment(batch, recipient, "10.00");
        Payment overLimit = newPayment(batch, recipient, "5000.01");
        Payment badNumber = newPayment(batch, "12345", "10.00");

        // The duplicate goes first, to show that arrival order does not matter.
        for (Payment payment : List.of(duplicate, first, overLimit, badNumber)) {
            processor.process(payment);
        }

        assertThat(statusOf(first)).isEqualTo("SUCCEEDED");
        assertThat(List.of(statusOf(duplicate), statusOf(overLimit), statusOf(badNumber))).containsOnly("FAILED");
        assertThat(provider.keysFor(recipient)).containsExactly(first.idempotencyKey().toString());
        assertThat(provider.keysFor("12345")).isEmpty();
        assertThat(balance()).isEqualByComparingTo("990.00");
    }
}
