CREATE TABLE transfer_request (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    idempotency_key varchar(64) NOT NULL,
    product_account_number varchar(16) NOT NULL CHECK (product_account_number ~ '^[0-9]{16}$'),
    destination_cip varchar(20) NOT NULL CHECK (destination_cip ~ '^[0-9]{20}$'),
    destination_account_number varchar(16) NOT NULL CHECK (destination_account_number ~ '^[0-9]{16}$'),
    amount numeric(19,4) NOT NULL CHECK (amount > 0),
    currency char(3) NOT NULL CHECK (currency = 'PEN'),
    description varchar(140),
    status varchar(20) NOT NULL,
    rejection_code varchar(40),
    rejection_detail varchar(255),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    completed_at timestamptz,
    account_operation_id uuid UNIQUE,
    recovery_required boolean NOT NULL DEFAULT false,
    UNIQUE (user_id, idempotency_key),
    CHECK ((status = 'PENDING' AND rejection_code IS NULL AND account_operation_id IS NULL AND completed_at IS NULL)
        OR (status = 'COMPLETED' AND rejection_code IS NULL AND account_operation_id IS NOT NULL AND completed_at IS NOT NULL)
        OR (status = 'REJECTED' AND rejection_code IS NOT NULL AND account_operation_id IS NULL AND completed_at IS NULL))
);
CREATE TABLE outbox_event (
    id uuid PRIMARY KEY,
    aggregate_id uuid NOT NULL REFERENCES transfer_request(id),
    event_type varchar(60) NOT NULL,
    payload jsonb NOT NULL,
    created_at timestamptz NOT NULL,
    published_at timestamptz,
    attempt_count integer NOT NULL,
    next_attempt_at timestamptz NOT NULL,
    UNIQUE (aggregate_id, event_type)
);
CREATE TABLE processed_event (event_id uuid PRIMARY KEY, consumed_at timestamptz NOT NULL);
