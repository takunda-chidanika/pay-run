package com.payrun.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.payrun.api.batch.BatchRepository;
import com.payrun.api.batch.BatchRepository.BatchView;
import com.payrun.api.batch.BatchStatus;
import com.payrun.api.ledger.Payment;
import com.payrun.api.ledger.Reconciliation;
import com.payrun.api.ledger.ReconciliationService;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Real PostgreSQL, scripted provider. Each test class gets a fresh context and provider. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "payrun.provider.read-timeout=300ms",
                "payrun.provider.retry-delay=1ms",
                // Smaller than the test files, so the feeder really pages and really blocks.
                "payrun.raw-threads.workers=4",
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

    @Autowired
    protected BatchRepository batches;

    @LocalServerPort
    private int port;

    protected RestClient api;

    @BeforeEach
    void client() {
        api = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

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

    protected long upload(String csv, String engine) {
        ResponseEntity<String> response = post(csv, engine);
        assertThat(response.getStatusCode().value()).isEqualTo(202);
        String location = response.getHeaders().getLocation().toString();
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    protected ResponseEntity<String> post(String csv, String engine) {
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

    protected int cancel(long id) {
        return api.post().uri("/api/batches/{id}/cancel", id).retrieve().toBodilessEntity().getStatusCode().value();
    }

    protected BatchView awaitStatus(long id, BatchStatus expected) {
        return await().atMost(Duration.ofSeconds(20))
                .until(() -> batches.find(id).orElseThrow(), batch -> batch.status() == expected);
    }
}
