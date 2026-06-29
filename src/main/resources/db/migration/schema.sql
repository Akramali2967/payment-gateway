-- ============================================================================
-- merchants: the tenant root of the system. Every other table hangs off this
-- one via merchant_id. is_active is a soft-delete flag rather than a DELETE
-- statement because financial history (orders/transactions) must never be
-- orphaned or lost when a merchant is suspended or closes their account.
-- api_key and email are uniquely indexed because both are used as lookup
-- keys on the hot path (login, API-key auth).
-- ============================================================================
CREATE TABLE IF NOT EXISTS merchants (
    id              VARCHAR(36) PRIMARY KEY,
    email           VARCHAR(255) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    business_name   VARCHAR(255) NOT NULL,
    api_key         VARCHAR(255) NOT NULL UNIQUE,
    callback_url    VARCHAR(512),
    role            VARCHAR(20) NOT NULL,
    plan            VARCHAR(20) NOT NULL,
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL
);

-- ============================================================================
-- orders: a payment intent. The unique composite index on (merchant_id,
-- idempotency_key) is the actual correctness guarantee behind idempotent
-- order creation — it is what makes a duplicate INSERT fail under a race,
-- which OrderService relies on as the fallback when the Redis cache misses.
-- version supports optimistic locking so concurrent status transitions
-- (e.g. capture + refund racing) fail loudly instead of corrupting state.
-- ============================================================================
CREATE TABLE IF NOT EXISTS orders (
    id               VARCHAR(36) PRIMARY KEY,
    merchant_id      VARCHAR(36) NOT NULL REFERENCES merchants(id),
    amount           DECIMAL(19,2) NOT NULL,
    currency         VARCHAR(3) NOT NULL,
    idempotency_key  VARCHAR(255) NOT NULL,
    status           VARCHAR(20) NOT NULL,
    receipt_id       VARCHAR(255),
    version          BIGINT NOT NULL DEFAULT 0,
    created_at       TIMESTAMP NOT NULL,
    updated_at       TIMESTAMP NOT NULL,
    CONSTRAINT uq_order_merchant_idem UNIQUE (merchant_id, idempotency_key)
);
CREATE INDEX IF NOT EXISTS idx_order_merchant_id ON orders(merchant_id);
CREATE INDEX IF NOT EXISTS idx_order_status ON orders(status);
CREATE INDEX IF NOT EXISTS idx_order_created_at ON orders(created_at);

-- ============================================================================
-- transactions: one payment attempt against an order. merchant_id is
-- denormalized here (rather than requiring a join through orders) because
-- merchant-scoped and admin-wide transaction listings are a hot, frequent
-- query path — paying a small storage cost to index it directly avoids an
-- N+1 join on every page of results.
-- ============================================================================
CREATE TABLE IF NOT EXISTS transactions (
    id              VARCHAR(36) PRIMARY KEY,
    order_id        VARCHAR(36) NOT NULL REFERENCES orders(id),
    merchant_id     VARCHAR(36) NOT NULL REFERENCES merchants(id),
    amount          DECIMAL(19,2) NOT NULL,
    status          VARCHAR(20) NOT NULL,
    failure_reason  VARCHAR(512),
    version         BIGINT NOT NULL DEFAULT 0,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_txn_order_id ON transactions(order_id);
CREATE INDEX IF NOT EXISTS idx_txn_merchant_id ON transactions(merchant_id);
CREATE INDEX IF NOT EXISTS idx_txn_status ON transactions(status);
CREATE INDEX IF NOT EXISTS idx_txn_created_at ON transactions(created_at);

-- ============================================================================
-- webhooks: one row PER DELIVERY ATTEMPT (not per logical event), so the
-- full retry history is auditable from the table alone. next_retry_at is
-- indexed implicitly via the status+next_retry_at scan the retry scheduler
-- runs every 30s to find due retries.
-- ============================================================================
CREATE TABLE IF NOT EXISTS webhooks (
    id               VARCHAR(36) PRIMARY KEY,
    merchant_id      VARCHAR(36) NOT NULL REFERENCES merchants(id),
    transaction_id   VARCHAR(36) NOT NULL REFERENCES transactions(id),
    target_url       VARCHAR(512) NOT NULL,
    payload          TEXT NOT NULL,
    status           VARCHAR(20) NOT NULL,
    attempt_count    INT NOT NULL DEFAULT 0,
    last_http_status INT,
    next_retry_at    TIMESTAMP,
    created_at       TIMESTAMP NOT NULL,
    updated_at       TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_webhook_merchant_id ON webhooks(merchant_id);
CREATE INDEX IF NOT EXISTS idx_webhook_status ON webhooks(status);
CREATE INDEX IF NOT EXISTS idx_webhook_transaction_id ON webhooks(transaction_id);

-- ============================================================================
-- refresh_tokens: persisted (not stateless) so rotation + reuse detection is
-- possible at all. token_hash is unique and stores only a SHA-256 digest —
-- never the raw secret — so a DB leak alone can't be replayed as a session.
-- family_id groups every token descended from one login; revoking by
-- family_id is the operation that kills an entire compromised session chain
-- in a single statement.
-- ============================================================================
CREATE TABLE IF NOT EXISTS refresh_tokens (
    id           VARCHAR(36) PRIMARY KEY,
    merchant_id  VARCHAR(36) NOT NULL REFERENCES merchants(id),
    token_hash   VARCHAR(255) NOT NULL UNIQUE,
    family_id    VARCHAR(36) NOT NULL,
    expires_at   TIMESTAMP NOT NULL,
    revoked      BOOLEAN NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMP NOT NULL,
    updated_at   TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_refresh_merchant_id ON refresh_tokens(merchant_id);
