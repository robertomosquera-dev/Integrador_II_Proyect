import pytest
from unittest.mock import Mock

from users.models import UserStatus
from users.schemas import UserRequest, UserResponse
from users.service import UserService


def create_user(service: UserService) -> UserResponse:
    request = UserRequest(
        names="Roberto Alonso",
        surnames="Mosquera Perales",
        email="roberto@example.com",
        password="ClaveDePrueba123!",
        phone="999999999",
        mac_address="device_01",
        document="77533368",
    )

    return service.save_user(request)


def test_new_user_is_active(user_service: UserService):
    user = create_user(user_service)

    assert user.status == UserStatus.ACTIVE


def test_save_user_passes_permission_names(user_service: UserService):
    user_service.permission_service.assign_to_user = Mock()
    request = UserRequest(
        names="Roberto Alonso",
        surnames="Mosquera Perales",
        email="roberto@example.com",
        password="ClaveDePrueba123!",
        phone="999999999",
        mac_address="device_01",
        document="77533368",
        permissions=["users.read", "users.write"],
    )

    saved_user = user_service.save_user(request)

    user_service.permission_service.assign_to_user.assert_called_once_with(
        user_id=saved_user.id,
        permission_names=request.permissions,
    )


def test_suspend_active_user(user_service: UserService):
    user = create_user(user_service)

    user_service.change_status(
        user.id,
        UserStatus.SUSPENDED,
    )

    saved_user = user_service.get_user_by_id(user.id)

    assert saved_user.status == UserStatus.SUSPENDED


def test_reactivate_suspended_user(user_service: UserService):
    user = create_user(user_service)

    user_service.change_status(
        user.id,
        UserStatus.SUSPENDED,
    )

    user_service.change_status(
        user.id,
        UserStatus.ACTIVE,
    )

    saved_user = user_service.get_user_by_id(user.id)

    assert saved_user.status == UserStatus.ACTIVE


def test_blocked_user_cannot_be_reactivated(
    user_service: UserService,
):
    user = create_user(user_service)

    user_service.change_status(
        user.id,
        UserStatus.BLOCKED,
    )

    with pytest.raises(ValueError):
        user_service.change_status(
            user.id,
            UserStatus.ACTIVE,
        )

    saved_user = user_service.get_user_by_id(user.id)

    assert saved_user.status == UserStatus.BLOCKED


def test_inactive_user_cannot_be_suspended(
    user_service: UserService,
):
    user = create_user(user_service)

    user_service.change_status(
        user.id,
        UserStatus.INACTIVE,
    )

    with pytest.raises(ValueError):
        user_service.change_status(
            user.id,
            UserStatus.SUSPENDED,
        )

    saved_user = user_service.get_user_by_id(user.id)

    assert saved_user.status == UserStatus.INACTIVE
