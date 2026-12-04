from datetime import datetime, timezone
from uuid import uuid4, UUID
from .models import NotificationOutbox


def envelope(user_id, event_type):
    event_id = str(uuid4())
    return dict(eventId=event_id, eventType=event_type, eventVersion=1, source='User Service',
                occurredAt=datetime.now(timezone.utc).isoformat(), correlationId=event_id, userId=str(user_id))


def verification_event(user_id, challenge_id, purpose, code, expires):
    return dict(envelope(user_id, 'USER_VERIFICATION_CODE_REQUESTED'), challengeId=str(challenge_id),
                purpose=purpose, code=code, expiresAt=expires.isoformat())


def verification(session, user_id, challenge_id, purpose, code, expires):
    payload = verification_event(user_id, challenge_id, purpose, code, expires)
    session.add(NotificationOutbox(id=UUID(payload['eventId']), topic='user.verification.requested', user_id=user_id, event_type=payload['eventType'], correlation_id=UUID(payload['correlationId']), payload=payload))
    session.flush()


def activated(session, user_id, activation_id):
    payload = dict(envelope(user_id, 'USER_ACTIVATED'), activationId=str(activation_id))
    session.add(NotificationOutbox(id=UUID(payload['eventId']), topic='user.lifecycle.events', user_id=user_id, event_type=payload['eventType'], correlation_id=UUID(payload['correlationId']), payload=payload))
    session.flush()
