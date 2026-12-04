"""Separate process: python -B -m notifications.relay. Never logs event contents."""
import json
import logging
from config import require_setting
import time
from datetime import datetime, timedelta, timezone
from uuid import uuid4
from sqlalchemy import select, text
from sqlalchemy.exc import SQLAlchemyError
from kafka import KafkaProducer
from kafka.errors import KafkaError
from database import SessionLocal
from .models import NotificationOutbox

log = logging.getLogger(__name__)


def expire_intentions(session):
    session.execute(text("""UPDATE user_notification_outbox SET payload=NULL,cancelled_at=now()
            WHERE published_at IS NULL AND cancelled_at IS NULL AND payload->>'expiresAt' IS NOT NULL
              AND (payload->>'expiresAt')::timestamptz<=now()"""))
    session.execute(text("DELETE FROM user_notification_outbox WHERE created_at<now()-interval '365 days' AND (published_at IS NOT NULL OR cancelled_at IS NOT NULL)"))


def dispatch(producer):
    now = datetime.now(timezone.utc)
    with SessionLocal.begin() as session:
        expire_intentions(session)
        row = session.scalar(select(NotificationOutbox).where(
            NotificationOutbox.published_at.is_(None), NotificationOutbox.cancelled_at.is_(None), NotificationOutbox.next_attempt_at <= now,
            (NotificationOutbox.lease_until.is_(None) | (NotificationOutbox.lease_until < now))
        ).order_by(NotificationOutbox.next_attempt_at).with_for_update(skip_locked=True).limit(1))
        if row is None:
            return False
        token = uuid4()
        row.lease_id, row.lease_until = token, now + timedelta(seconds=45)
        row.attempts += 1
        event_id, topic, payload, attempts = row.id, row.topic, row.payload, row.attempts
    try:
        # No transaction or PostgreSQL connection is retained while waiting for Kafka.
        producer.send(topic, key=str(event_id).encode(), value=json.dumps(payload).encode()).get(timeout=15)
    except KafkaError:
        with SessionLocal.begin() as session:
            row = session.get(NotificationOutbox, event_id, with_for_update=True)
            if row.lease_id == token:
                row.lease_until = None
                row.last_error = 'BROKER_UNAVAILABLE'
                row.next_attempt_at = datetime.now(timezone.utc) + timedelta(seconds=min(300, 2 ** min(attempts, 8)))
        return True
    with SessionLocal.begin() as session:
        row = session.get(NotificationOutbox, event_id, with_for_update=True)
        if row.lease_id == token:
            row.published_at = datetime.now(timezone.utc)
            row.payload = None  # Sensitive code content is no longer needed after durable broker ack.
            row.lease_until = None
            row.last_error = None
    return True


def main():
    logging.basicConfig(level=logging.WARNING)
    # kafka-python debug logging can expose record values; keep it disabled.
    logging.getLogger('kafka').setLevel(logging.CRITICAL)
    while True:
        try:
            with SessionLocal.begin() as session:
                expire_intentions(session)
            producer = KafkaProducer(bootstrap_servers=require_setting('KAFKA_BOOTSTRAP_SERVERS').split(','),
                                     acks='all', enable_idempotence=True,
                                     request_timeout_ms=10000, max_block_ms=10000, api_version=(3, 7))
            try:
                while True:
                    if not dispatch(producer):
                        time.sleep(1)
            finally:
                producer.close(timeout=5)
        except (KafkaError, SQLAlchemyError):
            log.warning('Notification relay waiting for broker')
            time.sleep(3)

if __name__ == '__main__':
    main()
