-- Recover canonical identity from full Account v1 envelopes already persisted by the old inbox.
UPDATE notification_delivery SET user_id=(source_payload->>'userId')::uuid
WHERE user_id IS NULL AND source_payload->>'userId' ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$';
-- Keep a single logical financial tombstone even where old transport ids differed.
WITH ranked AS (
 SELECT id, 'transfer:'||(source_payload->>'operationId')||':'||user_id::text AS logical_key,
 row_number() OVER(PARTITION BY source_payload->>'operationId',user_id ORDER BY (source_event_key='transfer:'||(source_payload->>'operationId')||':'||user_id::text) DESC,(status='SENT') DESC,created_at,id) AS position,
 bool_or(status='SENT') OVER(PARTITION BY source_payload->>'operationId',user_id) AS already_accepted
 FROM notification_delivery WHERE notification_type='TRANSFER_COMPLETED' AND user_id IS NOT NULL
 AND source_payload->>'operationId' ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
) UPDATE notification_delivery d
 SET source_event_key=CASE WHEN r.position=1 THEN r.logical_key ELSE d.source_event_key END,
 status=CASE WHEN d.status IN ('PENDING','PROCESSING') AND (r.position>1 OR r.already_accepted) THEN 'SUPPRESSED' ELSE d.status END,
 last_error=CASE WHEN d.status IN ('PENDING','PROCESSING') AND (r.position>1 OR r.already_accepted) THEN 'LEGACY_DUPLICATE' ELSE d.last_error END
 FROM ranked r WHERE d.id=r.id;
UPDATE notification_delivery SET status='SUPPRESSED',last_error='LEGACY_RECIPIENT_METADATA_REQUIRED'
WHERE status='PENDING' AND user_id IS NULL;
UPDATE notification_delivery SET status='SUPPRESSED',last_error='INITIAL_ACCOUNT_OPENING'
WHERE status='PENDING' AND notification_type='ACCOUNT_STATUS_CHANGED'
AND (source_payload->>'previousStatus') IS NULL;
-- Do not retain potentially sensitive invalid payloads imported from the old diagnostic path.
UPDATE notification_delivery SET source_payload=NULL WHERE status='INVALID';
