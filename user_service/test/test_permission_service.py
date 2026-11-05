from unittest.mock import Mock
from uuid import uuid7

import pytest

from permissions.models import PermissionEntity, PermissionTarget
from permissions.repository import PermissionRepository
from permissions.service import PermissionService


def make_permission(name: str, target: PermissionTarget) -> PermissionEntity:
    return PermissionEntity(id=uuid7(), name=name, target=target)


@pytest.fixture
def permission_repository_mock():
    return Mock(spec=PermissionRepository)


@pytest.fixture
def permission_service_mock(permission_repository_mock):
    return PermissionService(permission_repository_mock)


def test_get_by_name_returns_permission(permission_service_mock, permission_repository_mock):
    permission = make_permission("admins.read", PermissionTarget.ADMIN)
    permission_repository_mock.find_by_name.return_value = permission

    assert permission_service_mock.get_by_name(permission.name) is permission
    permission_repository_mock.find_by_name.assert_called_once_with(permission.name)


def test_get_by_name_rejects_missing_permission(permission_service_mock, permission_repository_mock):
    permission_repository_mock.find_by_name.return_value = None

    with pytest.raises(ValueError, match="El permiso no existe"):
        permission_service_mock.get_by_name("unknown")


def test_get_all_deduplicates_names(permission_service_mock, permission_repository_mock):
    permission = make_permission("admins.read", PermissionTarget.ADMIN)
    permission_repository_mock.find_by_names.return_value = [permission]

    assert permission_service_mock.get_all([permission.name, permission.name]) == [permission]
    assert set(permission_repository_mock.find_by_names.call_args.args[0]) == {permission.name}


def test_get_all_rejects_missing_name(permission_service_mock, permission_repository_mock):
    permission_repository_mock.find_by_names.return_value = []

    with pytest.raises(ValueError, match="Uno o más permisos no existen"):
        permission_service_mock.get_all(["unknown"])


def test_empty_permissions_do_not_query_database(permission_service_mock, permission_repository_mock):
    admin_id = uuid7()

    permission_service_mock.assign_to_admin(admin_id, [])

    permission_repository_mock.find_by_names.assert_not_called()
    permission_repository_mock.assign_to_admin.assert_not_called()


def test_assign_to_admin_deduplicates_permissions(permission_service_mock, permission_repository_mock):
    permission = make_permission("admins.read", PermissionTarget.ADMIN)
    permission_repository_mock.find_by_names.return_value = [permission]
    admin_id = uuid7()

    permission_service_mock.assign_to_admin(admin_id, [permission.name, permission.name])

    permission_repository_mock.assign_to_admin.assert_called_once_with(
        admin_id=admin_id, permission_id=permission.id
    )


def test_assign_to_user_uses_user_target(permission_service_mock, permission_repository_mock):
    permission = make_permission("users.read", PermissionTarget.USER)
    permission_repository_mock.find_by_names.return_value = [permission]
    user_id = uuid7()

    permission_service_mock.assign_to_user(user_id, [permission.name])

    permission_repository_mock.assign_to_user.assert_called_once_with(
        user_id=user_id, permission_id=permission.id
    )


@pytest.mark.parametrize("target,assign_method", [
    (PermissionTarget.USER, "assign_to_admin"),
    (PermissionTarget.ADMIN, "assign_to_user"),
])
def test_assignment_rejects_wrong_target(
    permission_service_mock, permission_repository_mock, target, assign_method
):
    permission = make_permission("wrong.target", target)
    permission_repository_mock.find_by_names.return_value = [permission]

    with pytest.raises(ValueError, match="no corresponde"):
        getattr(permission_service_mock, assign_method)(uuid7(), [permission.name])

    permission_repository_mock.assign_to_admin.assert_not_called()
    permission_repository_mock.assign_to_user.assert_not_called()
