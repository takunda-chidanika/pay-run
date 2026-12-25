package com.payrun.api.ledger;

import java.math.BigDecimal;
import java.util.UUID;

/** Immutable, so it is safe to hand from the feeder thread to a worker. The live status is in the database. */
public record Payment(long id, long batchId, long accountId, String recipient, BigDecimal amount, UUID idempotencyKey) {
}
