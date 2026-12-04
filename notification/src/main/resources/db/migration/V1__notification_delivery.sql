CREATE TABLE notification_delivery (
    id UUID PRIMARY KEY,
    source_event_key VARCHAR(160) NOT NULL,
    notification_type VARCHAR(50) NOT NULL,
    source_topic VARCHAR(80) NOT NULL,
    source_payload JSONB NOT NULL,
    recipient VARCHAR(320),
    subject VARCHAR(255),
    html TEXT,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'SENT', 'DEAD', 'INVALID')),
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error VARCHAR(500),
    provider_message_id VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at TIMESTAMPTZ,
    CONSTRAINT uk_notification_delivery_source UNIQUE (source_event_key, notification_type)
);

CREATE INDEX idx_notification_delivery_due
    ON notification_delivery (next_attempt_at, created_at)
    WHERE status = 'PENDING';
CREATE INDEX idx_notification_delivery_status
    ON notification_delivery (status, created_at);
