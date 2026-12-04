package com.bup.notification.repository;

import com.bup.notification.dto.QueuedDelivery;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.*;
import java.util.*;

@Repository
@RequiredArgsConstructor
public class DeliveryRepository {
    private final JdbcTemplate jdbc;

    public void insert(
            String key,
            String type,
            String topic,
            String payload,
            UUID user,
            UUID challenge,
            String purpose,
            Instant expires,
            String status) {
        jdbc.update(
                """
INSERT INTO notification_delivery(id,source_event_key,notification_type,source_topic,source_payload,user_id,challenge_id,purpose,expires_at,status)
VALUES (?,?,?,?,?::jsonb,?,?,?,?,?) ON CONFLICT(source_event_key,notification_type) DO NOTHING
""",
                UUID.randomUUID(),
                key,
                type,
                topic,
                payload,
                user,
                challenge,
                purpose,
                expires == null ? null : java.sql.Timestamp.from(expires),
                status);
    }

    public void diagnose(String key, String type, String topic, String reason) {
        jdbc.update(
                "INSERT INTO"
                    + " notification_delivery(id,source_event_key,notification_type,source_topic,source_payload,status,last_error)"
                    + " VALUES (?,?,?,?,NULL,'INVALID',?) ON"
                    + " CONFLICT(source_event_key,notification_type) DO NOTHING",
                UUID.randomUUID(),
                key,
                type,
                topic,
                reason);
    }

    public Optional<QueuedDelivery> reserve(Duration lease) {
        return jdbc
                .query(
                        """
WITH candidate AS (
  SELECT id FROM notification_delivery
  WHERE (status='PENDING' AND next_attempt_at<=now()) OR (status='PROCESSING' AND lease_until<now())
  ORDER BY next_attempt_at,created_at LIMIT 1 FOR UPDATE SKIP LOCKED
) UPDATE notification_delivery d SET status='PROCESSING',lease_id=?,lease_until=now()+(? * interval '1 second'),
   attempt_count=attempt_count+1 FROM candidate c WHERE d.id=c.id RETURNING d.*
""",
                        (rs, n) ->
                                new QueuedDelivery(
                                        (UUID) rs.getObject("id"),
                                        (UUID) rs.getObject("lease_id"),
                                        (UUID) rs.getObject("user_id"),
                                        (UUID) rs.getObject("challenge_id"),
                                        rs.getString("purpose"),
                                        rs.getTimestamp("expires_at") == null
                                                ? null
                                                : rs.getTimestamp("expires_at").toInstant(),
                                        rs.getString("notification_type"),
                                        rs.getString("source_payload"),
                                        rs.getString("recipient"),
                                        rs.getString("subject"),
                                        rs.getString("html"),
                                        rs.getString("provider_payload"),
                                        rs.getInt("attempt_count")),
                        UUID.randomUUID(),
                        lease.toSeconds())
                .stream()
                .findFirst();
    }

    public boolean freeze(
            QueuedDelivery row, String recipient, String subject, String html, String body) {
        return jdbc.update(
                        "UPDATE notification_delivery SET"
                            + " recipient=?,subject=?,html=?,provider_payload=? WHERE id=? AND"
                            + " lease_id=? AND status='PROCESSING' AND lease_until>now()",
                        recipient,
                        subject,
                        html,
                        body,
                        row.id(),
                        row.leaseId())
                == 1;
    }

    public boolean finish(
            QueuedDelivery row, String status, String providerId, String error, Duration delay) {
        return jdbc.update(
                        """
UPDATE notification_delivery SET status=?,provider_message_id=COALESCE(?,provider_message_id),last_error=?,
 sent_at=CASE WHEN ?='SENT' THEN now() ELSE sent_at END, next_attempt_at=now()+(? * interval '1 second'),lease_until=NULL,
 source_payload=CASE WHEN purpose IS NOT NULL AND ?<>'PENDING' THEN NULL ELSE source_payload END,
 html=CASE WHEN purpose IS NOT NULL AND ?<>'PENDING' THEN NULL ELSE html END,
 provider_payload=CASE WHEN purpose IS NOT NULL AND ?<>'PENDING' THEN NULL ELSE provider_payload END
WHERE id=? AND lease_id=? AND status='PROCESSING'
""",
                        status,
                        providerId,
                        error,
                        status,
                        delay.toSeconds(),
                        status,
                        status,
                        status,
                        row.id(),
                        row.leaseId())
                == 1;
    }

    public void purge() {
        jdbc.update(
                """
UPDATE notification_delivery SET status='SUPPRESSED',source_payload=NULL,html=NULL,provider_payload=NULL,last_error='EXPIRED',lease_until=NULL
WHERE purpose IS NOT NULL AND expires_at<=now() AND status IN ('PENDING','PROCESSING')
""");
        jdbc.update(
                """
UPDATE notification_delivery SET source_payload=NULL,html=NULL,provider_payload=NULL,recipient=NULL,subject=NULL
WHERE created_at<now()-interval '30 days' AND status IN ('SENT','DEAD','INVALID','SUPPRESSED')
""");
        jdbc.update(
                "DELETE FROM notification_delivery WHERE created_at<now()-interval '365 days' AND"
                    + " status IN ('SENT','DEAD','INVALID','SUPPRESSED')");
    }
}
