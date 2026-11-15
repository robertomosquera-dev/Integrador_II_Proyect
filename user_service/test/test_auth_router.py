from uuid import UUID, uuid7

from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from admins.models import AdminEntity, AdminPermissionEntity, AdminStatus
from auth.dependencies import get_auth_service
from auth.service import AuthService
from main import app
from permissions.models import PermissionEntity, PermissionTarget
from security.passwords import verify_password
from security.tokens import create_access_token, verify_access_token
from users.schemas import UserRequest


def test_register_admin_creates_admin_through_http(
    auth_service: AuthService,
    db_session: Session,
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


def test_face_login_after_registration_through_http(
    auth_client: TestClient,
    registration_request: UserRequest,
    registration_photo: bytes,
    db_session: Session,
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

    login = auth_client.post(
        "/auth/login/face",
        data={"mac_id": registration_request.mac_address},
        files={
            "face": ("face.jpg", registration_photo, "image/jpeg"),
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )

    assert login.status_code == 200, login.text
    assert login.json()["token_type"] == "bearer"
    payload = verify_access_token(login.json()["access_token"])
    assert payload.subject_id == UUID(registration.json()["id"])
    assert payload.principal_type == "user"
    assert permission.name in payload.permissions


def test_face_login_rejects_unknown_mac_through_http(
    auth_client: TestClient,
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


def test_face_login_rejects_different_person_through_http(
    auth_client: TestClient,
    registration_request: UserRequest,
    registration_photo: bytes,
    different_person_photo: bytes,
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

    login = auth_client.post(
        "/auth/login/face",
        data={"mac_id": registration_request.mac_address},
        files={
            "face": ("face_2.png", different_person_photo, "image/png"),
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )

    assert login.status_code == 401
    assert "access_token" not in login.json()


def test_face_login_accepts_second_photo_of_same_person_through_http(
    auth_client: TestClient,
    registration_request: UserRequest,
    registration_photo: bytes,
    same_person_photo: bytes,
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
