from uuid import uuid7
from unittest.mock import Mock

import pytest
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from admins.models import AdminEntity, AdminStatus
from admins.schemas import AdminRequest, AdminResponse, AdminUpdate
from admins.service import AdminService
from security.passwords import verify_password


def create_admin(service: AdminService, email: str | None = None) -> AdminResponse:
    request = AdminRequest(
        names="Roberto Alonso",
        surnames="Mosquera Perales",
        email=email or f"admin-{uuid7()}@example.com",
        password="ClaveDePrueba123!",
    )
    return service.save_admin(request)


def test_save_and_get_admin_by_id(admin_service: AdminService, db_session: Session):
    admin = create_admin(admin_service)

    saved_admin = admin_service.get_admin_by_id(admin.id)
    entity = db_session.get(AdminEntity, admin.id)

    assert saved_admin == admin
    assert saved_admin.status == AdminStatus.ACTIVE
    assert entity.password_hash != "ClaveDePrueba123!"
    assert verify_password("ClaveDePrueba123!", entity.password_hash)
    assert not verify_password("OtraClave123!", entity.password_hash)


def test_save_admin_passes_permission_names(admin_service: AdminService):
    admin_service.permissions_service.assign_to_admin = Mock()
    request = AdminRequest(
        names="Roberto Alonso",
        surnames="Mosquera Perales",
        email=f"admin-{uuid7()}@example.com",
        password="ClaveDePrueba123!",
        permissions=["admins.read", "admins.write"],
    )

    saved_admin = admin_service.save_admin(request)

    admin_service.permissions_service.assign_to_admin.assert_called_once_with(
        admin_id=saved_admin.id,
        permission_names=request.permissions,
    )


def test_get_missing_admin(admin_service: AdminService):
    with pytest.raises(ValueError, match="El administrador no existe"):
        admin_service.get_admin_by_id(uuid7())


def test_update_admin(admin_service: AdminService, db_session: Session):
    admin = create_admin(admin_service)
    entity_before = db_session.get(AdminEntity, admin.id)
    password_hash = entity_before.password_hash

    updated = admin_service.update_admin(
        AdminUpdate(names="  Roberto  ", surnames="  Mosquera  "),
        admin.id,
    )

    assert updated.id == admin.id
    assert updated.names == "Roberto"
    assert updated.surnames == "Mosquera"
    assert updated.email == admin.email
    assert db_session.get(AdminEntity, admin.id).password_hash == password_hash
    assert admin_service.get_admin_by_id(admin.id) == updated


def test_update_missing_admin(admin_service: AdminService):
    with pytest.raises(ValueError, match="El administrador no existe"):
        admin_service.update_admin(
            AdminUpdate(names="Otro", surnames="Nombre"),
            uuid7(),
        )


def test_update_admin_status(admin_service: AdminService):
    admin = create_admin(admin_service)

    inactive = admin_service.update_admin(
        AdminUpdate(names=admin.names, surnames=admin.surnames, status=AdminStatus.INACTIVE),
        admin.id,
    )
    assert inactive.status == AdminStatus.INACTIVE
    assert admin_service.get_admin_by_id(admin.id).status == AdminStatus.INACTIVE

    active = admin_service.update_admin(
        AdminUpdate(names=admin.names, surnames=admin.surnames, status=AdminStatus.ACTIVE),
        admin.id,
    )
    assert active.status == AdminStatus.ACTIVE
    assert admin_service.get_admin_by_id(admin.id).status == AdminStatus.ACTIVE


@pytest.mark.parametrize("status_fields", [{}, {"status": None}])
def test_update_admin_without_status_preserves_it(
    admin_service: AdminService, status_fields: dict
):
    admin = create_admin(admin_service)
    admin_service.update_admin(
        AdminUpdate(names=admin.names, surnames=admin.surnames, status=AdminStatus.INACTIVE),
        admin.id,
    )

    updated = admin_service.update_admin(
        AdminUpdate(names="Nuevo nombre", surnames=admin.surnames, **status_fields),
        admin.id,
    )

    assert updated.names == "Nuevo nombre"
    assert updated.status == AdminStatus.INACTIVE


def test_duplicate_admin_email(admin_service: AdminService):
    admin = create_admin(admin_service)

    with pytest.raises(IntegrityError):
        create_admin(admin_service, email=admin.email)
