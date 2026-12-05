ALTER TABLE account_event_outbox DROP CONSTRAINT account_event_outbox_topic_check;
ALTER TABLE account_event_outbox ADD CONSTRAINT account_event_outbox_topic_check
    CHECK (topic IN ('account.status.changed', 'transfer.events', 'account.movements.created'));
