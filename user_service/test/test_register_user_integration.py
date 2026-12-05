from unittest.mock import Mock
from uuid import UUID, uuid7

import numpy as np
import pytest
from biometrics.identity import InvalidCapture
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from auth.service import AuthService
from permissions.models import PermissionEntity, PermissionTarget
from security.passwords import verify_password
from users.models import UserEntity, UserPermissionEntity, UserStatus
from users.schemas import UserRequest


@pytest.mark.usefixtures("accepted_liveness")
def test_register_user_with_real_biometric_models(
    registration_photo: bytes,
    auth_client: TestClient,
    db_session: Session,
    registration_request: UserRequest,
    account_http,
):
    response = auth_client.post(
        "/auth/register/user",
        data={"request": registration_request.model_dump_json()},
        files={
            "face": ("face.jpg", registration_photo, "image/jpeg"),
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )

    assert response.status_code == 201, response.text
    assert response.json()["accountProvisioningStatus"] == "READY"
    user_id = UUID(response.json()["id"])
    user = db_session.get(UserEntity, user_id)
    assert user is not None
    assert len(user.embedding) == 128
    assert all(np.isfinite(user.embedding))


@pytest.mark.usefixtures("accepted_liveness")
@pytest.mark.parametrize("available", [True, False])
def test_register_user_creates_account_with_user_permissions(
    auth_client: TestClient,
    db_session: Session,
    registration_request: UserRequest,
    registration_image: bytes,
    monkeypatch: pytest.MonkeyPatch,
    account_http,
    available,
):
    calls, hook = account_http
    if not available:
        def unavailable(call):
            raise ConnectionError("Account unavailable")
        hook[0] = unavailable
    user_permission = PermissionEntity(
        id=uuid7(), name=f"users.test.{uuid7()}", target=PermissionTarget.USER
    )
    admin_permission = PermissionEntity(
        id=uuid7(), name=f"admins.test.{uuid7()}", target=PermissionTarget.ADMIN
    )
    db_session.add_all([user_permission, admin_permission])
    db_session.flush()

    detector = Mock()
    detector.detect.return_value = (1, np.zeros((1, 15), dtype=np.float32))
    embedding = np.arange(128, dtype=np.float32).reshape(1, 128)
    generate_embedding = Mock(return_value=embedding)
    monkeypatch.setattr("biometrics.landing_models.crear_detector", lambda: detector)
    monkeypatch.setattr("biometrics.identity.generar_embedding", generate_embedding)

    response = auth_client.post(
        "/auth/register/user",
        data={"request": registration_request.model_dump_json()},
        files={
            "face": ("rostro.png", registration_image, "image/png"),
            "face_video": ("video.mp4", b"video-pendiente", "video/mp4"),
        },
    )

    assert response.status_code == 201, response.text
    body = response.json()
    user_id = UUID(body["id"])
    assert body["accountProvisioningStatus"] == ("READY" if available else "PENDING")
    assert calls == [(str(user_id), {"ownerFullName": "Usuario De Prueba", "email": str(registration_request.email)})]
    assert body["email"] == str(registration_request.email)
    assert body["status"] == UserStatus.INACTIVE.value
    assert "password" not in body
    assert "password_hash" not in body
    assert "embedding" not in body

    detector.setInputSize.assert_called_once_with((320, 320))
    detector.detect.assert_called_once()
    generate_embedding.assert_called_once()

    user = db_session.get(UserEntity, user_id)
    assert user is not None
    assert user.embedding == pytest.approx(embedding.reshape(-1).tolist())
    assert user.password_hash != registration_request.password
    assert verify_password(registration_request.password, user.password_hash)

    assigned_ids = set(db_session.scalars(
        select(UserPermissionEntity.permission_id).where(
            UserPermissionEntity.user_id == user_id
        )
    ))
    assert user_permission.id in assigned_ids
    assert admin_permission.id not in assigned_ids


@pytest.mark.usefixtures("accepted_liveness")
def test_register_user_rejects_invalid_image(
    auth_service: AuthService,
    registration_request: UserRequest,
    db_session: Session,
):
    with pytest.raises(InvalidCapture, match="No se pudo cargar"):
        auth_service.register_user(registration_request, b"imagen-invalida", b"")

    assert db_session.scalar(
        select(UserEntity).where(UserEntity.email == str(registration_request.email))
    ) is None


@pytest.mark.usefixtures("accepted_liveness")
def test_register_user_rejects_photo_without_face(
    auth_service: AuthService,
    registration_request: UserRequest,
    registration_image: bytes,
    db_session: Session,
):
    with pytest.raises(InvalidCapture, match="No se detectó ningún rostro"):
        auth_service.register_user(registration_request, registration_image, b"")

    assert db_session.scalar(
        select(UserEntity).where(UserEntity.email == str(registration_request.email))
    ) is None


@pytest.mark.usefixtures("accepted_liveness")
def test_register_user_rejects_multiple_faces(
    auth_service: AuthService,
    registration_request: UserRequest,
    registration_image: bytes,
    db_session: Session,
    monkeypatch: pytest.MonkeyPatch,
):
    detector = Mock()
    detector.detect.return_value = (2, np.zeros((2, 15), dtype=np.float32))
    monkeypatch.setattr("biometrics.landing_models.crear_detector", lambda: detector)

    with pytest.raises(InvalidCapture, match="Solo se permite un rostro"):
        auth_service.register_user(registration_request, registration_image, b"")

    assert db_session.scalar(
        select(UserEntity).where(UserEntity.email == str(registration_request.email))
    ) is None
