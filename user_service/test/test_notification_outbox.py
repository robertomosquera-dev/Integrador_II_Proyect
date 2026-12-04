from uuid import uuid4
from datetime import datetime, timezone, timedelta
from notifications.models import NotificationOutbox
from notifications.events import verification_event

def test_verification_uses_persisted_generation_and_expiry():
    generation, user = uuid4(), uuid4()
    expires = datetime.now(timezone.utc) + timedelta(minutes=5)
    event = verification_event(user, generation, 'ACTIVATION', 'test-only', expires)
    assert event['challengeId'] == str(generation)
    assert event['userId'] == str(user)
    assert event['expiresAt'] == expires.isoformat()
    assert event['eventVersion'] == 1
    assert event['eventId'] == event['correlationId']
    assert 'email' not in event


def test_code_and_activation_share_business_session(db_session, user_service, registration_request):
    from sqlalchemy import select
    from users.models import UserCodeVerificationEntity
    user = user_service.save_user(registration_request, [0.0] * 128)
    challenge = db_session.scalar(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id == user.id))
    rows = db_session.scalars(select(NotificationOutbox).where(NotificationOutbox.user_id == user.id)).all()
    assert len(rows) == 1
    import hmac
    correct = hmac.compare_digest(rows[0].payload['code'], challenge.code)
    assert correct, 'Persisted code comparison failed (redacted)'
    assert rows[0].payload['challengeId'] == str(challenge.id)
    assert rows[0].payload['expiresAt'] == challenge.expires_at.isoformat()
    user_service.activate_user(user.id, challenge.code)
    user_service.activate_user(user.id, challenge.code)
    rows = db_session.scalars(select(NotificationOutbox).where(NotificationOutbox.user_id == user.id)).all()
    assert len([r for r in rows if r.payload['eventType'] == 'USER_ACTIVATED']) == 1


def test_internal_recipient_requires_independent_credential(auth_client, db_session, monkeypatch):
    from main import app
    from dependencies import get_db_session
    monkeypatch.setenv('NOTIFICATION_INTERNAL_TOKEN', 'internal-test-only')
    app.dependency_overrides[get_db_session] = lambda: db_session
    path = '/internal/notifications/recipients/' + str(uuid4())
    assert auth_client.get(path).status_code == 401
    assert auth_client.get(path, headers={'X-Notification-Token': 'incorrect'}).status_code == 401
    assert auth_client.get(path, headers={'X-Notification-Token': 'internal-test-only'}).status_code == 404


def test_relay_failure_and_restart_preserve_event_id(db_session, user_service, registration_request, monkeypatch):
    from contextlib import contextmanager
    from sqlalchemy import select, delete
    db_session.execute(delete(NotificationOutbox))  # Isolated fixture transaction; rolled back at test teardown.
    from kafka.errors import KafkaTimeoutError
    from notifications import relay
    user_service.save_user(registration_request, [0.0] * 128)
    row = db_session.scalar(select(NotificationOutbox))
    event_id = row.id
    @contextmanager
    def begin():
        with db_session.begin_nested():
            yield db_session
    Sessions = type('Sessions', (), {'begin': staticmethod(begin)})
    monkeypatch.setattr(relay, 'SessionLocal', Sessions)
    class Broken:
        def send(self, *args, **kwargs):
            raise KafkaTimeoutError()
    relay.dispatch(Broken())
    db_session.refresh(row)
    assert row.id == event_id and row.published_at is None and row.payload is not None
    row.next_attempt_at = datetime.now(timezone.utc) - timedelta(seconds=1)
    db_session.flush()
    class Confirmed:
        def send(self, topic, key, value):
            assert key == str(event_id).encode()
            class Ack:
                def get(self, timeout): return None
            return Ack()
    relay.dispatch(Confirmed())
    db_session.refresh(row)
    assert row.published_at is not None and row.payload is None


def test_outbox_failure_rolls_back_registration(db_session, user_service, registration_request):
    import pytest
    from sqlalchemy import text, select
    from sqlalchemy.exc import SQLAlchemyError
    from users.models import UserEntity
    with pytest.raises(SQLAlchemyError):
        with db_session.begin_nested():
            db_session.execute(text('ALTER TABLE user_notification_outbox RENAME TO notification_outbox_unavailable'))
            user_service.save_user(registration_request, [0.0] * 128)
    assert db_session.scalar(select(UserEntity).where(UserEntity.email == str(registration_request.email))) is None


def test_failed_activation_outbox_keeps_code_usable(db_session, user_service, registration_request):
    import pytest
    from sqlalchemy import text, select
    from sqlalchemy.exc import SQLAlchemyError
    from users.models import UserEntity, UserCodeVerificationEntity, UserStatus
    user = user_service.save_user(registration_request, [0.0] * 128)
    challenge = db_session.scalar(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id == user.id))
    with pytest.raises(SQLAlchemyError):
        with db_session.begin_nested():
            db_session.execute(text('ALTER TABLE user_notification_outbox RENAME TO notification_outbox_unavailable'))
            user_service.activate_user(user.id, challenge.code)
    db_session.expire_all()
    assert db_session.get(UserEntity, user.id).status == UserStatus.INACTIVE
    assert db_session.get(UserCodeVerificationEntity, challenge.id).is_used


def test_recipient_checks_canonical_generation_expiry_and_use(db_session, user_service, registration_request, monkeypatch):
    from sqlalchemy import select
    from users.models import UserCodeVerificationEntity
    from notifications.router import recipient
    monkeypatch.setenv('NOTIFICATION_INTERNAL_TOKEN', 'internal-test-only')
    user = user_service.save_user(registration_request, [0.0] * 128)
    original = db_session.scalar(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id == user.id))
    original_id = original.id
    def resolve(generation):
        return recipient(user.id, db_session, 'internal-test-only', 'ACTIVATION', generation)
    assert resolve(original.id)['email'] == user.email
    assert resolve(original.id)['valid']
    assert not resolve(uuid4())['valid']
    original.expires_at = datetime.now(timezone.utc) - timedelta(seconds=1)
    db_session.flush()
    assert not resolve(original.id)['valid']
    user_service.regenerate_activation_code(user.id)
    assert not resolve(original_id)['valid']
    current = db_session.scalar(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id == user.id))
    assert resolve(current.id)['valid']
    user_service.activate_user(user.id, current.code)
    assert not resolve(current.id)['valid']


import pytest
@pytest.mark.parametrize('existing_device_table', [True, False])
def test_new_migration_preserves_existing_device_flow(db_session, existing_device_table):
    import importlib
    from sqlalchemy import text, inspect
    from alembic.migration import MigrationContext
    from alembic.operations import Operations
    migration = importlib.import_module('migrations.versions.f124ab809e31_notification_outbox')
    with db_session.begin_nested():
        db_session.execute(text('DROP TABLE user_notification_outbox'))
        if existing_device_table:
            db_session.execute(text('ALTER TABLE device_change_requests DROP COLUMN notification_generation'))
        else:
            db_session.execute(text('DROP TABLE device_change_requests'))
        with Operations.context(MigrationContext.configure(db_session.connection())):
            migration.upgrade()
        schema = inspect(db_session.connection())
        assert 'payload' in {column['name'] for column in schema.get_columns('user_notification_outbox')}
        assert 'notification_generation' in {column['name'] for column in schema.get_columns('device_change_requests')}
