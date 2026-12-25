package com.payrun.provider;

import static org.assertj.core.api.Assertions.assertThat;

import com.payrun.provider.PaymentController.Outcome;
import com.payrun.provider.PaymentController.PaymentRequest;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PaymentControllerTest {

    private static PaymentController controller(double failureRate, double timeoutRate, int maxConcurrent) {
        var properties = new ProviderProperties(
                Duration.ZERO, failureRate, timeoutRate, Duration.ofMillis(1), maxConcurrent, 42);
        return new PaymentController(properties, new PaymentStore());
    }

    private static PaymentRequest request(int i) {
        return new PaymentRequest("2637" + (10_000_000 + i), new BigDecimal("25.00"));
    }

    @Test
    void failuresFollowTheConfiguredRatesAndRepeatExactly() {
        var first = controller(0.10, 0.10, 1);
        var second = controller(0.10, 0.10, 1);
        Map<Outcome, Integer> counts = new EnumMap<>(Outcome.class);

        for (int i = 0; i < 10_000; i++) {
            Outcome outcome = first.outcomeFor(request(i));
            assertThat(second.outcomeFor(request(i))).isEqualTo(outcome);
            counts.merge(outcome, 1, Integer::sum);
        }

        assertThat(counts.get(Outcome.DECLINE)).isBetween(850, 1150);
        assertThat(counts.get(Outcome.PAY_THEN_HANG)).isBetween(400, 600);
        assertThat(counts.get(Outcome.HANG_WITHOUT_PAYING)).isBetween(400, 600);
    }

    @Test
    void refusesWithTooManyRequestsWhenFull() throws Exception {
        assertThat(controller(0, 0, 0).pay("key", request(1)).getStatusCode().value()).isEqualTo(429);
    }

    @Test
    void retryAfterAHangFindsThePayment() throws Exception {
        var controller = controller(0, 1, 1);
        assertThat(controller.pay("key", request(1)).getStatusCode().value()).isEqualTo(504);
        assertThat(controller.pay("key", request(1)).getStatusCode().value()).isEqualTo(200);
        assertThat(controller.stats().paidCount()).isEqualTo(1);
    }
}
