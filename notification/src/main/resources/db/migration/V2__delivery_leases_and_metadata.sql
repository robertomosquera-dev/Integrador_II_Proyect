ALTER TABLE notification_delivery DROP CONSTRAINT notification_delivery_status_check;
ALTER TABLE notification_delivery ADD CONSTRAINT notification_delivery_status_check
 CHECK (status IN ('PENDING','PROCESSING','SENT','DEAD','INVALID','SUPPRESSED'));
ALTER TABLE notification_delivery ALTER COLUMN source_payload DROP NOT NULL;
ALTER TABLE notification_delivery ADD COLUMN user_id uuid;
ALTER TABLE notification_delivery ADD COLUMN challenge_id uuid;
ALTER TABLE notification_delivery ADD COLUMN purpose varchar(30);
ALTER TABLE notification_delivery ADD COLUMN expires_at timestamptz;
ALTER TABLE notification_delivery ADD COLUMN lease_id uuid;
ALTER TABLE notification_delivery ADD COLUMN lease_until timestamptz;
ALTER TABLE notification_delivery ADD COLUMN provider_payload text;
