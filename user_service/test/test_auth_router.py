from uuid import UUID, uuid7

from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from admins.models import AdminEntity, AdminPermissionEntity, AdminStatus
from auth.dependencies import get_auth_service
from auth.service import AuthService
from main import app
from security.passwords import verify_password
from security.tokens import create_access_token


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
