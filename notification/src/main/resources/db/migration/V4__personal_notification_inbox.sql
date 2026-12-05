CREATE TABLE user_notification (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    logical_key VARCHAR(160) NOT NULL UNIQUE,
    type VARCHAR(32) NOT NULL,
    title VARCHAR(120) NOT NULL,
    message VARCHAR(300) NOT NULL,
    operation_id UUID,
    product_id UUID,
    created_at TIMESTAMPTZ NOT NULL,
    read_at TIMESTAMPTZ
);

CREATE INDEX user_notification_owner_page
    ON user_notification (user_id, created_at DESC, id DESC);
