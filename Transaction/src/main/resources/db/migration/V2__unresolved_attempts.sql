-- A pending request may have been sent even when its response was lost.
ALTER TABLE transfer_request ADD COLUMN unresolved_attempts integer NOT NULL DEFAULT 1
    CHECK (unresolved_attempts >= 0);
UPDATE transfer_request SET unresolved_attempts = 0 WHERE status <> 'PENDING';
