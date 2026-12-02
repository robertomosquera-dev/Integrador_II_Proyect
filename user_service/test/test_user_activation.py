import json
from uuid import UUID, uuid7

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.orm import Session

from security.tokens import verify_access_token
from users.models import UserEntity, UserStatus
from users.schemas import UserRequest
from users.service import UserService


PASSWORD = "ClaveDePrueba123!"


def create_user(service: UserService, request: UserRequest):
    return service.save_user(request, [0.0] * 128)


def test_new_user_registers_inactive(
    auth_client: TestClient,
    registration_request: UserRequest,
    registration_photo: bytes,
    authorized_liveness_video: bytes,
    db_session: Session,
):
    response = auth_client.post(
        "/auth/register/user",
        data={"request": registration_request.model_dump_json()},
        files={
            "face": ("face.jpg", registration_photo, "image/jpeg"),
            "face_video": ("video.mp4", authorized_liveness_video, "video/mp4"),
        },
    )

    assert response.status_code == 201, response.text
    assert response.json()["status"] == "inactive"
    entity = db_session.get(UserEntity, UUID(response.json()["id"]))
    assert entity is not None
    assert entity.status == UserStatus.INACTIVE


def test_registration_rejects_client_supplied_active_status(
    auth_client: TestClient,
    registration_request: UserRequest,
    registration_photo: bytes,
):
    request_data = json.loads(registration_request.model_dump_json())
    request_data["status"] = "active"

    response = auth_client.post(
        "/auth/register/user",
        data={"request": json.dumps(request_data)},
        files={
            "face": ("face.jpg", registration_photo, "image/jpeg"),
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )

    assert response.status_code == 422


def test_inactive_user_cannot_login(
    auth_client: TestClient,
    user_service: UserService,
    registration_request: UserRequest,
):
    user = create_user(user_service, registration_request)

    response = auth_client.post(
        "/auth/login/credentials/user",
        json={"document": user.document, "password": PASSWORD, "mac_id": user.mac_address},
    )

    assert response.status_code == 401
    assert "access_token" not in response.json()


def test_verify_activates_inactive_user(
    auth_client: TestClient,
    user_service: UserService,
    registration_request: UserRequest,
    db_session: Session,
    activation_code,
):
    user = create_user(user_service, registration_request)

    response = auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": activation_code(user.id)})

    assert response.status_code == 204
    assert response.content == b""
    assert db_session.get(UserEntity, user.id).status == UserStatus.ACTIVE


def test_verify_active_user_is_idempotent(
    auth_client: TestClient,
    user_service: UserService,
    registration_request: UserRequest,
    db_session: Session,
    activation_code,
):
    user = create_user(user_service, registration_request)
    first = auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": activation_code(user.id)})
    second = auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": activation_code(user.id)})

    assert first.status_code == 204
    assert second.status_code == 204
    assert db_session.get(UserEntity, user.id).status == UserStatus.ACTIVE


def test_active_user_can_login_after_verification(
    auth_client: TestClient,
    user_service: UserService,
    registration_request: UserRequest,
    activation_code,
):
    user = create_user(user_service, registration_request)
    verification = auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": activation_code(user.id)})
    assert verification.status_code == 204

    login = auth_client.post(
        "/auth/login/credentials/user",
        json={"document": user.document, "password": PASSWORD, "mac_id": user.mac_address},
    )

    assert login.status_code == 200
    assert verify_access_token(login.json()["access_token"]).subject_id == user.id


def test_user_credentials_login_requires_mac_id(
    auth_client: TestClient,
    user_service: UserService,
    registration_request: UserRequest,
    activation_code,
):
    user = create_user(user_service, registration_request)
    user_service.activate_user(user.id, activation_code(user.id))

    response = auth_client.post(
        "/auth/login/credentials/user",
        json={"document": user.document, "password": PASSWORD},
    )

    assert response.status_code == 422


def test_user_credentials_login_requires_device_change_for_wrong_mac_id(
    auth_client: TestClient,
    fake_redis,
    user_service: UserService,
    registration_request: UserRequest,
    activation_code,
):
    user = create_user(user_service, registration_request)
    user_service.activate_user(user.id, activation_code(user.id))

    response = auth_client.post(
        "/auth/login/credentials/user",
        json={"document": user.document, "password": PASSWORD, "mac_id": "otro-dispositivo"},
    )

    assert response.status_code == 202
    assert "access_token" not in response.json()
    assert response.json()["status"] == "device_change_required"
    assert fake_redis.values == {}


def test_verify_unknown_user_rejects_unassociated_code(auth_client: TestClient):
    response = auth_client.patch(f"/auth/users/{uuid7()}/verify", params={"code": "12345"})

    assert response.status_code == 409
    assert "codigo relacionado" in response.json()["detail"]


@pytest.mark.parametrize("current_status", [UserStatus.BLOCKED, UserStatus.SUSPENDED])
def test_verify_rejects_blocked_or_suspended_user(
    auth_client: TestClient,
    user_service: UserService,
    registration_request: UserRequest,
    db_session: Session,
    current_status: UserStatus,
    activation_code,
):
    user = create_user(user_service, registration_request)
    entity = db_session.get(UserEntity, user.id)
    entity.status = current_status
    db_session.flush()

    response = auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": activation_code(user.id)})

    assert response.status_code == 409
    assert db_session.get(UserEntity, user.id).status == current_status


def test_verify_does_not_require_authentication(
    auth_client: TestClient,
    user_service: UserService,
    registration_request: UserRequest,
    db_session: Session,
    activation_code,
):
    user = create_user(user_service, registration_request)

    response = auth_client.patch(f"/auth/users/{user.id}/verify", params={"code": activation_code(user.id)})

    assert response.status_code == 204
    assert db_session.get(UserEntity, user.id).status == UserStatus.ACTIVE
