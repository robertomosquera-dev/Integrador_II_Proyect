from uuid import UUID

from .exceptions import PermissionNotFoundError, MissingPermissionsError
from .models import PermissionEntity,PermissionTarget
from .repository import PermissionRepository


class PermissionService:
    def __init__(self, repository: PermissionRepository):
        self.repository = repository

    def get_by_name(self, name: str) -> PermissionEntity:
        entity = self.repository.find_by_name(name)
        if entity is None:
            raise PermissionNotFoundError(field='name',value=name)
        return entity

    def get_all(self, names: list[str]) -> list[PermissionEntity]:
        unique_names = set(names)
        if not unique_names:
            return []
        entities = self.repository.find_by_names(list(unique_names))
        if len(entities) != len(unique_names):
            raise MissingPermissionsError()
        return entities

    def _get_permissions_for_target(
            self,
            permission_names: list[str],
            target: PermissionTarget,
    ) -> list[PermissionEntity]:
        permissions = self.get_all(list(set(permission_names)))
        for permission in permissions:
            if permission.target != target:
                raise MissingPermissionsError(message=f"El permiso {permission.name} no corresponde a {target.value}")
        return permissions

    def assign_to_admin(
            self,
            admin_id: UUID,
            permission_names: list[str],
    ) -> None:
        permissions = self._get_permissions_for_target(
            permission_names,
            PermissionTarget.ADMIN,
        )

        for permission in permissions:
            self.repository.assign_to_admin(
                admin_id=admin_id,
                permission_id=permission.id,
            )

    def assign_to_user(
            self,
            user_id: UUID,
            permission_names: list[str],
    ) -> None:
        permissions = self._get_permissions_for_target(
            permission_names,
            PermissionTarget.USER,
        )

        for permission in permissions:
            self.repository.assign_to_user(
                user_id=user_id,
                permission_id=permission.id,
            )
