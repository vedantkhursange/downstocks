-- DownStocks schema, version 1: multi-user paper trading.
-- Every per-user table references users(id) ON DELETE CASCADE, so deleting a user removes all their data.
-- Money is NUMERIC (exact decimals), never floating point.

CREATE TABLE users (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    display_name       VARCHAR(60)  NOT NULL,
    password_hash      VARCHAR(100),
    role               VARCHAR(10)  NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    status             VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'DISABLED')),
    created_at         TIMESTAMPTZ  NOT NULL,
    last_login_at      TIMESTAMPTZ,
    terms_accepted_at  TIMESTAMPTZ
);

-- An email or phone a user logs in with (one of each per user, unique across everyone).
CREATE TABLE auth_identity (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type         VARCHAR(10)  NOT NULL CHECK (type IN ('EMAIL', 'PHONE')),
    value        VARCHAR(254) NOT NULL,
    verified_at  TIMESTAMPTZ,
    CONSTRAINT uq_identity UNIQUE (type, value),
    CONSTRAINT uq_identity_per_user UNIQUE (user_id, type)
);

CREATE TABLE otp_code (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    target       VARCHAR(254) NOT NULL,
    purpose      VARCHAR(10)  NOT NULL,
    user_id      BIGINT REFERENCES users (id) ON DELETE CASCADE,
    code_hash    VARCHAR(64)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    expires_at   TIMESTAMPTZ  NOT NULL,
    attempts     INTEGER      NOT NULL DEFAULT 0,
    consumed_at  TIMESTAMPTZ
);
CREATE INDEX ix_otp_target ON otp_code (target, purpose) WHERE consumed_at IS NULL;

CREATE TABLE session_token (
    token_hash  VARCHAR(64)  PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ  NOT NULL,
    expires_at  TIMESTAMPTZ  NOT NULL,
    user_agent  VARCHAR(200),
    ip          VARCHAR(64)
);
CREATE INDEX ix_session_user ON session_token (user_id);

CREATE TABLE audit_log (
    id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id  BIGINT       REFERENCES users (id) ON DELETE CASCADE,
    action   VARCHAR(40)  NOT NULL,
    detail   VARCHAR(300),
    time     TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ix_audit_user ON audit_log (user_id, id DESC);

-- One paper-trading account per user.
CREATE TABLE account (
    user_id      BIGINT         PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    cash         NUMERIC(18, 2) NOT NULL,
    total_added  NUMERIC(18, 2) NOT NULL,
    created_at   TIMESTAMPTZ    NOT NULL,
    version      BIGINT         NOT NULL DEFAULT 0
);

-- Every change to an account's cash that is not a trade: opening balance, add, withdraw, reset.
CREATE TABLE fund_txn (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id        BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    time           TIMESTAMPTZ    NOT NULL,
    kind           VARCHAR(20)    NOT NULL,
    amount         NUMERIC(18, 2) NOT NULL,
    balance_after  NUMERIC(18, 2) NOT NULL,
    note           VARCHAR(200)
);
CREATE INDEX ix_fund_user ON fund_txn (user_id, id DESC);

CREATE TABLE paper_order (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id          BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at       TIMESTAMPTZ    NOT NULL,
    updated_at       TIMESTAMPTZ    NOT NULL,
    trade_date       DATE           NOT NULL,
    instrument_key   VARCHAR(200)   NOT NULL,
    symbol           VARCHAR(100)   NOT NULL,
    instrument_type  VARCHAR(10)    NOT NULL,
    lot_size         INTEGER        NOT NULL DEFAULT 1,
    side             VARCHAR(4)     NOT NULL CHECK (side IN ('BUY', 'SELL')),
    product          VARCHAR(4)     NOT NULL CHECK (product IN ('MIS', 'CNC', 'NRML')),
    order_type       VARCHAR(6)     NOT NULL CHECK (order_type IN ('MARKET', 'LIMIT', 'SL', 'SLM')),
    status           VARCHAR(16)    NOT NULL,
    qty              INTEGER        NOT NULL CHECK (qty > 0),
    price            NUMERIC(14, 4) NOT NULL DEFAULT 0,
    trigger_price    NUMERIC(14, 4) NOT NULL DEFAULT 0,
    filled_qty       INTEGER        NOT NULL DEFAULT 0,
    avg_price        NUMERIC(14, 4) NOT NULL DEFAULT 0,
    message          VARCHAR(300),
    amo              BOOLEAN        NOT NULL DEFAULT FALSE,
    stop_loss        NUMERIC(14, 4) NOT NULL DEFAULT 0,
    target           NUMERIC(14, 4) NOT NULL DEFAULT 0,
    group_id         VARCHAR(40),
    tag              VARCHAR(20),
    seen             BOOLEAN        NOT NULL DEFAULT FALSE
);
CREATE INDEX ix_order_user_date ON paper_order (user_id, trade_date);
CREATE INDEX ix_order_working ON paper_order (status) WHERE status IN ('OPEN', 'TRIGGER_PENDING');
CREATE INDEX ix_order_group ON paper_order (group_id);

-- One fill of an order. Positions and holdings are rebuilt from these, so they can never drift.
CREATE TABLE trade (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id          BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    order_id         BIGINT         NOT NULL REFERENCES paper_order (id) ON DELETE CASCADE,
    time             TIMESTAMPTZ    NOT NULL,
    trade_date       DATE           NOT NULL,
    instrument_key   VARCHAR(200)   NOT NULL,
    symbol           VARCHAR(100)   NOT NULL,
    instrument_type  VARCHAR(10)    NOT NULL,
    side             VARCHAR(4)     NOT NULL CHECK (side IN ('BUY', 'SELL')),
    product          VARCHAR(4)     NOT NULL CHECK (product IN ('MIS', 'CNC', 'NRML')),
    qty              INTEGER        NOT NULL CHECK (qty > 0),
    price            NUMERIC(14, 4) NOT NULL,
    charges          NUMERIC(18, 2) NOT NULL DEFAULT 0,
    realised_pnl     NUMERIC(18, 2) NOT NULL DEFAULT 0,
    group_id         VARCHAR(40),
    tag              VARCHAR(20)
);
CREATE INDEX ix_trade_user ON trade (user_id, id);
CREATE INDEX ix_trade_user_date ON trade (user_id, trade_date);
CREATE INDEX ix_trade_user_key ON trade (user_id, instrument_key);
CREATE INDEX ix_trade_group ON trade (group_id);

CREATE TABLE journal_entry (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id          BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at       TIMESTAMPTZ    NOT NULL,
    trade_date       DATE,
    group_id         VARCHAR(40),
    instrument_key   VARCHAR(200),
    symbol           VARCHAR(100),
    side             VARCHAR(4),
    setup            VARCHAR(200),
    plan             VARCHAR(4000),
    entry            NUMERIC(14, 4) NOT NULL DEFAULT 0,
    stop             NUMERIC(14, 4) NOT NULL DEFAULT 0,
    target           NUMERIC(14, 4) NOT NULL DEFAULT 0,
    qty              INTEGER        NOT NULL DEFAULT 0,
    planned_risk     NUMERIC(18, 2) NOT NULL DEFAULT 0,
    status           VARCHAR(10),
    pnl              NUMERIC(18, 2) NOT NULL DEFAULT 0,
    charges          NUMERIC(18, 2) NOT NULL DEFAULT 0,
    r_multiple       NUMERIC(10, 2) NOT NULL DEFAULT 0,
    rules_followed   BOOLEAN,
    notes            VARCHAR(4000)
);
CREATE INDEX ix_journal_user ON journal_entry (user_id, id DESC);
CREATE INDEX ix_journal_group ON journal_entry (group_id);

CREATE TABLE watchlist (
    id        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id   BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name      VARCHAR(40) NOT NULL,
    position  INTEGER     NOT NULL DEFAULT 0
);
CREATE INDEX ix_watchlist_user ON watchlist (user_id, position);

CREATE TABLE watchlist_item (
    watchlist_id    BIGINT       NOT NULL REFERENCES watchlist (id) ON DELETE CASCADE,
    idx             INTEGER      NOT NULL,
    instrument_key  VARCHAR(200) NOT NULL,
    PRIMARY KEY (watchlist_id, idx)
);

CREATE TABLE chart_drawing (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    instrument_key  VARCHAR(200) NOT NULL,
    json            TEXT         NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_drawing UNIQUE (user_id, instrument_key)
);
