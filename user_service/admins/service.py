from uuid import UUID

from common.mapping import update_attributes
from permissions.service import PermissionService

from .models import AdminEntity
from .repository import AdminRepository
from .schemas import AdminRequest, AdminResponse, AdminUpdate
from security.passwords import hash_password

class AdminService:
    def __init__(
        self,
        repository: AdminRepository,
        permissions_service: PermissionService,
    ):
        self.repository = repository
        self.permissions_service = permissions_service

    def save_admin(self, admin: AdminRequest) -> AdminResponse:
        entity = AdminEntity(
            **admin.model_dump(exclude={"password", "permissions"}),
            password_hash=hash_password(admin.password),
        )

        saved_admin = self.repository.save(entity)

        self.permissions_service.assign_to_admin(
            admin_id=saved_admin.id,
            permission_names=admin.permissions,
        )

        return AdminResponse.model_validate(saved_admin)

    def get_admin_by_id(self, admin_id: UUID) -> AdminResponse:
        entity = self.repository.find_by_id(admin_id)

        if entity is None:
            raise ValueError("El administrador no existe")

        return AdminResponse.model_validate(entity)

    def update_admin(
        self,
        admin: AdminUpdate,
        admin_id: UUID,
    ) -> AdminResponse:
        entity = self.repository.find_by_id(admin_id)

        if entity is None:
            raise ValueError("El administrador no existe")

        update_attributes(entity, admin)

        updated_admin = self.repository.save(entity)

        return AdminResponse.model_validate(updated_admin)
