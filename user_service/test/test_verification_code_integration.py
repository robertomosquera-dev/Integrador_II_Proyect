from datetime import datetime, timedelta, timezone
from uuid import uuid7

from sqlalchemy import select

from users.models import UserCodeVerificationEntity, UserEntity, UserStatus
from security.passwords import hash_password


def seed_user(db_session, request, code_value):
    user = UserEntity(**request.model_dump(exclude={"password"}), password_hash=hash_password(request.password), embedding=[0.0] * 128, status=UserStatus.INACTIVE)
    db_session.add(user)
    db_session.flush()
    code = UserCodeVerificationEntity(user_id=user.id, code=code_value, is_used=False, expires_at=datetime.now(timezone.utc) + timedelta(minutes=10))
    db_session.add(code)
    db_session.flush()
    return user, code


def test_registration_generates_code_and_verifies(auth_client, user_service, registration_request, db_session):
    user = user_service.save_user(registration_request, [0.0] * 128)
    code = db_session.scalar(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id == user.id))
    assert code is not None
    assert len(code.code) == 5
    response = auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": code.code})
    assert response.status_code == 204, response.text
    db_session.expire_all()
    assert db_session.get(UserEntity, user.id).status == UserStatus.ACTIVE


def test_code_for_another_user_cannot_activate(auth_client, user_service, registration_request, db_session):
    first, code = seed_user(db_session, registration_request, "12345")
    second_request = registration_request.model_copy(update={"email": f"{uuid7()}@example.com", "mac_address": str(uuid7()), "document": "11111111"})
    second, _ = seed_user(db_session, second_request, "54321")
    response = auth_client.patch(f"/auth/users/{second.id}/verify", params={"code": code.code})
    assert response.status_code == 409
    db_session.expire_all()
    assert db_session.get(UserEntity, second.id).status == UserStatus.INACTIVE


def test_expired_code_is_rejected(auth_client, user_service, registration_request, db_session):
    user, code = seed_user(db_session, registration_request, "12345")
    code.expires_at = datetime.now(timezone.utc) - timedelta(minutes=1)
    db_session.flush()
    response = auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": code.code})
    assert response.status_code == 409


def test_regenerate_expired_code_and_activate(auth_client, user_service, registration_request, db_session):
    user = user_service.save_user(registration_request, [0.0] * 128)
    old = db_session.scalar(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id == user.id))
    old_code = old.code
    old.expires_at = datetime.now(timezone.utc) - timedelta(seconds=1)
    db_session.flush()

    response = auth_client.post(f"/auth/users/{user.id}/activation-code")
    assert response.status_code == 204, response.text
    codes = db_session.scalars(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id == user.id)).all()
    assert len(codes) == 1
    new = codes[0]
    assert new.code != old_code
    assert new.expires_at > datetime.now(timezone.utc)
    assert auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": old_code}).status_code == 409
    assert auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": new.code}).status_code == 204
    assert db_session.get(UserEntity, user.id).status == UserStatus.ACTIVE


def test_regeneration_replaces_current_code_and_rejects_unknown_user(auth_client, user_service, registration_request, db_session):
    user = user_service.save_user(registration_request, [0.0] * 128)
    old = db_session.scalar(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id == user.id)).code
    assert auth_client.post(f"/auth/users/{user.id}/activation-code").status_code == 204
    assert auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": old}).status_code == 409
    assert auth_client.post(f"/auth/users/{uuid7()}/activation-code").status_code == 409
