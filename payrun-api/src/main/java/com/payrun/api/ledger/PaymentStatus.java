package com.payrun.api.ledger;

/**
 * RESERVED means the provider was never called. SENT and UNKNOWN mean it may have paid.
 * All three still hold money from the float.
 */
public enum PaymentStatus {
    PENDING, RESERVED, SENT, SUCCEEDED, FAILED, UNKNOWN
}
