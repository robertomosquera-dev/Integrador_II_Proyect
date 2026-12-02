CREATE TABLE account_event_outbox (
    id UUID PRIMARY KEY,
    topic VARCHAR(80) NOT NULL,
    event_key VARCHAR(255) NOT NULL,
    event_type VARCHAR(80) NOT NULL,
    event_version INTEGER NOT NULL CHECK (event_version > 0),
    correlation_id UUID NOT NULL,
    payload JSONB NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error VARCHAR(500),
    published_at TIMESTAMPTZ,
    CONSTRAINT account_event_outbox_topic_check
        CHECK (topic IN ('account.status.changed', 'transfer.events'))
);

CREATE INDEX idx_account_event_outbox_due
    ON account_event_outbox (next_attempt_at, created_at)
    WHERE published_at IS NULL;
CREATE INDEX idx_account_event_outbox_published
    ON account_event_outbox (published_at)
    WHERE published_at IS NOT NULL;
