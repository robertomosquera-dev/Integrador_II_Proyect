CREATE TABLE transfer_execution (
    idempotency_key VARCHAR(64) PRIMARY KEY,
    user_id UUID NOT NULL,
    source_account_number VARCHAR(16) NOT NULL,
    destination_cip VARCHAR(20) NOT NULL,
    destination_account_number VARCHAR(16) NOT NULL,
    amount NUMERIC(19,4) NOT NULL CHECK (amount > 0),
    operation_id UUID UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
