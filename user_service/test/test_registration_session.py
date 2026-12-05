from datetime import datetime, timedelta, timezone
from uuid import UUID

import pytest
from sqlalchemy import select

from auth.router import complete_registration
from notifications.models import NotificationOutbox
from security.tokens import verify_access_token
from users.models import UserCodeVerificationEntity, UserEntity, UserStatus


def test_register_then_activate_returns_login_session(
    auth_client, registration_request, registration_photo, authorized_liveness_video,
    db_session, activation_code, account_http, fake_redis,
):
    registered = auth_client.post(
        "/auth/register/user",
        data={"request": registration_request.model_dump_json()},
        files={"face": ("face.jpg", registration_photo), "face_video": ("video.mp4", authorized_liveness_video)},
    )
    assert registered.status_code == 201
    data = registered.json()
    user_id = UUID(data["id"])
    assert registered.headers["Cache-Control"] == "no-store"
    assert data["status"] == "inactive" and "access_token" not in data
    context = data["registration_token"]
    assert auth_client.get("/users/me", headers={"Authorization": f"Bearer {context}"}).status_code == 401

    payload = {"code": activation_code(user_id), "registration_token": context, "mac_id": registration_request.mac_address}
    path = f"/auth/users/{user_id}/verify"
    verified = auth_client.patch(path, json=payload)
    assert verified.status_code == 200
    assert verified.headers["Cache-Control"] == "no-store"
    session = verified.json()
    assert session["token_type"] == "bearer"
    assert session["accountProvisioningStatus"] == "READY"
    claims = verify_access_token(session["access_token"])
    assert claims.subject_id == user_id
    assert f"session-{claims.jti}" in fake_redis.values
    assert auth_client.get("/users/me", headers={"Authorization": "Bearer " + session["access_token"]}).json()["id"] == str(user_id)

    replay = auth_client.patch(path, json=payload)
    assert replay.status_code == 409 and "access_token" not in replay.json()
    assert len(fake_redis.values) == 1
    assert len(account_http[0]) == 2
    events = db_session.scalars(select(NotificationOutbox.event_type).where(NotificationOutbox.user_id == user_id)).all()
    assert events.count("USER_ACTIVATED") == 1

    login = auth_client.post("/auth/login/credentials/user", json={
        "document": registration_request.document, "password": registration_request.password, "mac_id": registration_request.mac_address,
    })
    assert login.status_code == 200
    login_claims = verify_access_token(login.json()["access_token"])
    for field in ("sub", "principal_type", "permissions", "iss", "aud"):
        assert getattr(claims, field) == getattr(login_claims, field)
    assert claims.exp - claims.iat == login_claims.exp - login_claims.iat


@pytest.mark.parametrize("failure", ["wrong_code", "expired_code", "replaced_code", "wrong_device", "wrong_context", "expired_context"])
def test_invalid_activation_cannot_open_a_session(
    failure, user_service, registration_request, db_session, auth_client, fake_redis, account_http,
):
    saved = user_service.save_user(registration_request, [0.0] * 128)
    registered = complete_registration(db_session, saved)
    challenge = db_session.scalar(select(UserCodeVerificationEntity).where(UserCodeVerificationEntity.user_id == saved.id))
    payload = {"code": challenge.code, "registration_token": registered.registration_token, "mac_id": saved.mac_address}
    if failure == "wrong_code":
        payload["code"] = "00000"
    elif failure == "expired_code":
        challenge.expires_at = datetime.now(timezone.utc) - timedelta(seconds=1)
    elif failure == "replaced_code":
        auth_client.post(f"/auth/users/{saved.id}/activation-code").raise_for_status()
    elif failure == "wrong_device":
        payload["mac_id"] = "otro-dispositivo"
    elif failure == "wrong_context":
        payload["registration_token"] = "A" * 43
    else:
        db_session.get(UserEntity, saved.id).registration_context_expires_at = datetime.now(timezone.utc) - timedelta(seconds=1)
    db_session.flush()
    response = auth_client.patch(f"/auth/users/{saved.id}/verify", json=payload)
    assert response.status_code == 409
    assert "access_token" not in response.json()
    assert db_session.get(UserEntity, saved.id).status is UserStatus.INACTIVE
    assert not fake_redis.values
    assert len(account_http[0]) == 1


def test_regenerated_code_opens_session_while_account_is_pending(
    user_service, registration_request, db_session, auth_client, activation_code, account_http,
):
    saved = user_service.save_user(registration_request, [0.0] * 128)
    registered = complete_registration(db_session, saved)
    path = f"/auth/users/{saved.id}"
    assert auth_client.post(path + "/activation-code").status_code == 204

    def offline(call):
        raise TimeoutError("Account offline")

    account_http[1][0] = offline
    verified = auth_client.patch(path + "/verify", json={
        "code": activation_code(saved.id),
        "registration_token": registered.registration_token,
        "mac_id": saved.mac_address,
    })
    assert verified.status_code == 200
    assert verified.json()["accountProvisioningStatus"] == "PENDING"
    assert verify_access_token(verified.json()["access_token"]).subject_id == saved.id


def test_legacy_activation_consumes_context_without_opening_a_session(
    user_service, registration_request, db_session, auth_client, activation_code, fake_redis, account_http,
):
    saved = user_service.save_user(registration_request, [0.0] * 128)
    registered = complete_registration(db_session, saved)
    path = f"/auth/users/{saved.id}/verify"
    code = activation_code(saved.id)
    assert auth_client.patch(path, params={"code": code}).status_code == 204
    assert auth_client.patch(path, params={"code": code}).content == b""
    assert auth_client.patch(path, json={
        "code": code, "registration_token": registered.registration_token, "mac_id": saved.mac_address,
    }).status_code == 409
    assert db_session.get(UserEntity, saved.id).registration_context_hash is None
    assert not fake_redis.values
    assert len(account_http[0]) == 1
