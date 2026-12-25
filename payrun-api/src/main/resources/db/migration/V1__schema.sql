CREATE TABLE account (
    id      BIGINT PRIMARY KEY,
    name    TEXT           NOT NULL,
    balance NUMERIC(19, 2) NOT NULL CHECK (balance >= 0),
    version BIGINT         NOT NULL DEFAULT 0
);

CREATE TABLE batch (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_id  BIGINT      NOT NULL REFERENCES account (id),
    engine      TEXT        NOT NULL,
    status      TEXT        NOT NULL CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'CANCELLED', 'FAILED')),
    total       INT         NOT NULL DEFAULT 0,
    succeeded   INT         NOT NULL DEFAULT 0,
    failed      INT         NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at  TIMESTAMPTZ,
    finished_at TIMESTAMPTZ
);

CREATE TABLE payment (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    batch_id        BIGINT         NOT NULL REFERENCES batch (id),
    recipient       TEXT           NOT NULL,
    amount          NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    status          TEXT           NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'RESERVED', 'SENT', 'SUCCEEDED', 'FAILED', 'UNKNOWN')),
    idempotency_key UUID           NOT NULL UNIQUE,
    attempts        INT            NOT NULL DEFAULT 0,
    last_error      TEXT
);

CREATE INDEX payment_feed_idx ON payment (batch_id, status, id);
CREATE INDEX payment_duplicate_idx ON payment (batch_id, recipient, amount, id);

-- Amounts are always positive; the type gives the meaning.
--   balance  = OPENING - RESERVE + RELEASE
--   reserved = RESERVE - SETTLE - RELEASE
--   paid     = SETTLE
CREATE TABLE ledger_entry (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_id BIGINT         NOT NULL REFERENCES account (id),
    payment_id BIGINT REFERENCES payment (id),
    type       TEXT           NOT NULL CHECK (type IN ('OPENING', 'RESERVE', 'SETTLE', 'RELEASE')),
    amount     NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    created_at TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CHECK ((type = 'OPENING') = (payment_id IS NULL)),
    UNIQUE (payment_id, type)
);

CREATE INDEX ledger_entry_account_idx ON ledger_entry (account_id, type);
