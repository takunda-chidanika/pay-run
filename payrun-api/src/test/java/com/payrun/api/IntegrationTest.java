package com.payrun.api;

import com.payrun.api.ledger.Payment;
import com.payrun.api.ledger.Reconciliation;
import com.payrun.api.ledger.ReconciliationService;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Real PostgreSQL, scripted provider. Each test class gets a fresh context and provider. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "payrun.provider.read-timeout=300ms",
                "payrun.provider.retry-delay=1ms",
                // Smaller than the test files, so the feeder really pages and really blocks.
                "payrun.queue-capacity=2",
                "payrun.feeder-page-size=3"
        })
@DirtiesContext
public abstract class IntegrationTest {

    protected static final BigDecimal OPENING = new BigDecimal("1000.00");

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    protected static FakeProvider provider;

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void providerUrl(DynamicPropertyRegistry registry) {
        provider = new FakeProvider();
        registry.add("payrun.provider.base-url", provider::url);
    }

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected ReconciliationService reconciliation;

    @BeforeEach
    void resetMoney() {
        jdbc.execute("TRUNCATE ledger_entry, payment, batch");
        jdbc.update("UPDATE account SET balance = ? WHERE id = 1", OPENING);
        jdbc.update("INSERT INTO ledger_entry (account_id, type, amount) VALUES (1, 'OPENING', ?)", OPENING);
    }

    protected long newBatch() {
        return jdbc.queryForObject(
                "INSERT INTO batch (account_id, engine, status) VALUES (1, 'sequential', 'RUNNING') RETURNING id",
                Long.class);
    }

    protected Payment newPayment(long batchId, String recipient, String amount) {
        UUID key = UUID.randomUUID();
        long id = jdbc.queryForObject("""
                INSERT INTO payment (batch_id, recipient, amount, idempotency_key)
                VALUES (?, ?, ?, ?) RETURNING id""", Long.class, batchId, recipient, new BigDecimal(amount), key);
        return new Payment(id, batchId, 1, recipient, new BigDecimal(amount), key);
    }

    protected String statusOf(Payment payment) {
        return jdbc.queryForObject("SELECT status FROM payment WHERE id = ?", String.class, payment.id());
    }

    protected BigDecimal balance() {
        return jdbc.queryForObject("SELECT balance FROM account WHERE id = 1", BigDecimal.class);
    }

    protected Reconciliation reconcile(long batchId) {
        return reconciliation.reconcile(batchId, 1);
    }
}
