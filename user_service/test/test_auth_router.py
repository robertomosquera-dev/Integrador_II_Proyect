import pytest
import json
from datetime import datetime, timezone
from time import time
from uuid import UUID, uuid7

from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from admins.models import AdminEntity, AdminPermissionEntity, AdminStatus
from admins.schemas import AdminRequest
from admins.service import AdminService
from auth.dependencies import get_auth_service
from auth.service import AuthService
from main import app
from permissions.models import PermissionEntity, PermissionTarget
from security.passwords import verify_password
from security.tokens import create_access_token, verify_access_token
from users.schemas import UserRequest
from users.service import UserService


def test_user_credentials_login_through_its_public_endpoint(
    auth_client: TestClient,
    fake_redis,
    user_service: UserService,
    registration_request: UserRequest,
    activation_code,
):
    user = user_service.save_user(registration_request, [0.0] * 128)
    user_service.activate_user(user.id, activation_code(user.id))

    before = int(time())
    response = auth_client.post(
        "/auth/login/credentials/user",
        json={
            "document": user.document,
            "password": registration_request.password,
            "mac_id": user.mac_address,
        },
    )
    after = int(time())

    assert response.status_code == 200, response.text
    payload = verify_access_token(response.json()["access_token"])
    assert payload.subject_id == user.id
    assert payload.principal_type == "user"
    session = json.loads(fake_redis.values[f"session-{payload.jti}"])
    assert session["user_id"] == str(user.id)
    assert session["full_name"] == f"{user.names} {user.surnames}"
    assert session["jti"] == payload.jti
    assert datetime.fromisoformat(session["expires_at"]) == datetime.fromtimestamp(payload.exp, timezone.utc)
    assert session["is_revoked"] is False
    assert set(session) == {"user_id", "full_name", "jti", "expires_at", "is_revoked"}
    assert payload.exp - after <= fake_redis.ttls[f"session-{payload.jti}"] <= payload.exp - before


def test_admin_credentials_login_through_its_public_endpoint(
    auth_client: TestClient,
    fake_redis,
    admin_service: AdminService,
):
    request = AdminRequest(
        names="Ana",
        surnames="García",
        email=f"admin-login-{uuid7()}@example.com",
        password="ClaveDePrueba123!",
    )
    admin = admin_service.save_admin(request)

    response = auth_client.post(
        "/auth/login/credentials/admin",
        json={"email": request.email, "password": request.password},
    )

    assert response.status_code == 200, response.text
    payload = verify_access_token(response.json()["access_token"])
    assert payload.subject_id == admin.id
    assert payload.principal_type == "admin"
    assert fake_redis.values == {}


def test_credentials_endpoints_reject_fields_from_other_contract(
    auth_client: TestClient,
):
    user_response = auth_client.post(
        "/auth/login/credentials/user",
        json={
            "email": "test@example.com",
            "password": "ClaveDePrueba123!",
            "mac_id": "dispositivo-1",
            "principal_type": "user",
        },
    )
    admin_response = auth_client.post(
        "/auth/login/credentials/admin",
        json={
            "email": "test@example.com",
            "password": "ClaveDePrueba123!",
            "mac_id": "dispositivo-1",
        },
    )

    assert user_response.status_code == 422
    assert admin_response.status_code == 422


def test_register_admin_creates_admin_through_http(
    auth_service: AuthService,
    db_session: Session,
    fake_redis,
):
    app.dependency_overrides[get_auth_service] = lambda: auth_service

    email = f"admin-router-{uuid7()}@example.com"
    password = "ClaveDePrueba123!"

    token = create_access_token(uuid7(), "admin", "Administrador de prueba", ["admins.create"])
    try:
        with TestClient(app) as client:
            response = client.post(
                "/auth/register/admin",
                headers={"Authorization": f"Bearer {token}"},
                json={
                    "names": "Ana",
                    "surnames": "García",
                    "email": email,
                    "password": password,
                    "permissions": [],
                },
            )
    finally:
        app.dependency_overrides.clear()

    assert response.status_code == 201, response.text
    body = response.json()
    admin_id = UUID(body["id"])
    assert body["email"] == email
    assert body["names"] == "Ana"
    assert body["surnames"] == "García"
    assert body["status"] == "active"
    assert "password" not in body
    assert "password_hash" not in body

    admin = db_session.get(AdminEntity, admin_id)
    assert admin is not None
    assert admin.status == AdminStatus.ACTIVE
    assert admin.password_hash != password
    assert verify_password(password, admin.password_hash)
    assignments = db_session.scalars(
        select(AdminPermissionEntity).where(
            AdminPermissionEntity.admin_id == admin_id,
        )
    ).all()
    assert assignments == []


@pytest.mark.usefixtures("accepted_liveness")
def test_face_login_after_registration_through_http(
    auth_client: TestClient,
    fake_redis,
    user_service: UserService,
    registration_request: UserRequest,
    registration_photo: bytes,
    db_session: Session,
    activation_code,
):
    permission = PermissionEntity(
        id=uuid7(),
        name=f"users.face.router.{uuid7()}",
        target=PermissionTarget.USER,
    )
    db_session.add(permission)
    db_session.flush()

    registration = auth_client.post(
        "/auth/register/user",
        data={"request": registration_request.model_dump_json()},
        files={
            "face": ("face.jpg", registration_photo, "image/jpeg"),
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )
    assert registration.status_code == 201, registration.text
    user_service.activate_user(UUID(registration.json()["id"]), activation_code(UUID(registration.json()["id"])))

    before = int(time())
    login = auth_client.post(
        "/auth/login/face",
        data={"mac_id": registration_request.mac_address},
        files={
            "face": ("face.jpg", registration_photo, "image/jpeg"),
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )

    after = int(time())
    assert login.status_code == 200, login.text
    assert login.json()["token_type"] == "bearer"
    payload = verify_access_token(login.json()["access_token"])
    assert payload.subject_id == UUID(registration.json()["id"])
    assert payload.principal_type == "user"
    assert permission.name in payload.permissions
    session = json.loads(fake_redis.values[f"session-{payload.jti}"])
    assert session["user_id"] == str(UUID(registration.json()["id"]))
    assert session["full_name"] == f"{registration_request.names} {registration_request.surnames}"
    assert session["jti"] == payload.jti
    assert datetime.fromisoformat(session["expires_at"]) == datetime.fromtimestamp(payload.exp, timezone.utc)
    assert session["is_revoked"] is False
    assert set(session) == {"user_id", "full_name", "jti", "expires_at", "is_revoked"}
    assert payload.exp - after <= fake_redis.ttls[f"session-{payload.jti}"] <= payload.exp - before


@pytest.mark.usefixtures("accepted_liveness")
def test_face_login_rejects_unknown_mac_through_http(
    auth_client: TestClient,
    fake_redis,
    registration_photo: bytes,
):
    response = auth_client.post(
        "/auth/login/face",
        data={"mac_id": f"unknown-{uuid7()}"},
        files={
            "face": ("face.jpg", registration_photo, "image/jpeg"),
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )

    assert response.status_code == 401, response.text
    assert fake_redis.values == {}


def test_face_login_rejects_different_person_through_http(
    auth_client: TestClient,
    user_service: UserService,
    registration_request: UserRequest,
    registration_photo: bytes,
    different_person_photo: bytes,
    authorized_liveness_video: bytes,
    activation_code,
):
    registration = auth_client.post(
        "/auth/register/user",
        data={"request": registration_request.model_dump_json()},
        files={
            "face": ("face.jpg", registration_photo, "image/jpeg"),
            "face_video": ("video.mp4", authorized_liveness_video, "video/mp4"),
        },
    )
    assert registration.status_code == 201, registration.text
    user_service.activate_user(UUID(registration.json()["id"]), activation_code(UUID(registration.json()["id"])))

    login = auth_client.post(
        "/auth/login/face",
        data={"mac_id": registration_request.mac_address},
        files={
            "face": ("face_2.png", different_person_photo, "image/png"),
            "face_video": ("video.mp4", authorized_liveness_video, "video/mp4"),
        },
    )

    assert login.status_code == 401
    assert "access_token" not in login.json()


@pytest.mark.usefixtures("accepted_liveness")
def test_face_login_accepts_second_photo_of_same_person_through_http(
    auth_client: TestClient,
    user_service: UserService,
    registration_request: UserRequest,
    registration_photo: bytes,
    same_person_photo: bytes,
    activation_code,
):
    registration = auth_client.post(
        "/auth/register/user",
        data={"request": registration_request.model_dump_json()},
        files={
            "face": ("face.jpg", registration_photo, "image/jpeg"),
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )
    assert registration.status_code == 201, registration.text
    user_service.activate_user(UUID(registration.json()["id"]), activation_code(UUID(registration.json()["id"])))

    login = auth_client.post(
        "/auth/login/face",
        data={"mac_id": registration_request.mac_address},
        files={
            "face": ("face_3.jpg", same_person_photo, "image/jpeg"),
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )

    assert login.status_code == 200
    payload = verify_access_token(login.json()["access_token"])
    assert payload.subject_id == UUID(registration.json()["id"])
    assert payload.principal_type == "user"


@pytest.mark.usefixtures("accepted_liveness")
def test_face_login_matches_only_its_registered_account_through_http(
    auth_client: TestClient,
    fake_redis,
    user_service: UserService,
    registration_request: UserRequest,
    registration_photo: bytes,
    different_person_photo: bytes,
    third_person_photo: bytes,
    activation_code,
):
    photos = (
        ("face.jpg", registration_photo, "image/jpeg"),
        ("face_2.png", different_person_photo, "image/png"),
        ("face_4.jpeg", third_person_photo, "image/jpeg"),
    )
    accounts = []
    for index, photo in enumerate(photos, start=1):
        request = registration_request.model_copy(update={
            "email": f"face-matrix-{index}-{uuid7()}@example.com",
            "mac_address": f"face-matrix-{index}-{uuid7()}",
            "document": f"900000000{index}",
        })
        response = auth_client.post(
            "/auth/register/user",
            data={"request": request.model_dump_json()},
            files={
                "face": photo,
                "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
            },
        )
        assert response.status_code == 201, response.text
        accounts.append((UUID(response.json()["id"]), request.mac_address))

    inactive_login = auth_client.post(
        "/auth/login/face",
        data={"mac_id": accounts[2][1]},
        files={
            "face": photos[2],
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )
    assert inactive_login.status_code == 401
    assert "access_token" not in inactive_login.json()
    fake_redis.values.pop(f"login-attempts:{accounts[2][0]}")

    for user_id, _ in accounts:
        assert user_service.activate_user(user_id, activation_code(user_id))

    for account_index, (user_id, mac_address) in enumerate(accounts):
        for photo_index, photo in enumerate(photos):
            response = auth_client.post(
                "/auth/login/face",
                data={"mac_id": mac_address},
                files={
                    "face": photo,
                    "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
                },
            )
            if photo_index == account_index:
                assert response.status_code == 200, (account_index, photo_index, response.text)
                assert verify_access_token(response.json()["access_token"]).subject_id == user_id
            else:
                assert response.status_code == 401, (account_index, photo_index, response.text)
                assert "access_token" not in response.json()
