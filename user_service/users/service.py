from uuid import UUID
from .models import UserEntity, UserStatus
from .repository import UserRepository
from .schemas import UserRequest, UserResponse, UserUpdate
from common.mapping import update_attributes
from .states import validate_status_transition
from permissions.service import PermissionService
from security.passwords import hash_password

class UserService:
    def __init__(
            self,
            repository: UserRepository,
            permission_service: PermissionService
    ):
        self.repository = repository
        self.permission_service = permission_service

    def save_user(
            self,
            user: UserRequest,
            embedding: list[float],
    ) -> UserResponse:

        if len(embedding) != 128:
            raise ValueError(
                "El embedding debe contener 128 dimensiones"
            )

        entity = UserEntity(
            **user.model_dump(
                exclude={"password", "status"}
            ),
            embedding=embedding,
            password_hash=hash_password(user.password),
            status=UserStatus.INACTIVE,
        )

        saved_user = self.repository.save(entity)

        self.permission_service.assign_to_user_all(saved_user.id)

        return UserResponse.model_validate(saved_user)

    def activate_user(self, user_id: UUID) -> bool:
        entity = self.repository.find_by_id(user_id)
        if entity is None:
            return False
        if entity.status == UserStatus.ACTIVE:
            return True
        if entity.status != UserStatus.INACTIVE:
            raise ValueError("No se puede activar un usuario bloqueado o suspendido")
        entity.status = UserStatus.ACTIVE
        self.repository.save(entity)
        return True

    def get_user_by_id(
            self,
            user_id: UUID
    ) -> UserResponse:
        entity = self.repository.find_by_id(user_id)
        if entity is None:
            raise ValueError("El usuario no existe")
        return UserResponse.model_validate(entity)

    def update_user(
            self,
            user: UserUpdate,
            user_id: UUID,
    ) -> UserResponse:
        entity = self.repository.find_by_id(user_id)
        if entity is None:
            raise ValueError("El usuario no existe")
        update_attributes(entity, user)
        updated_user = self.repository.save(entity)
        return UserResponse.model_validate(updated_user)

    def change_status(self,user_id:UUID,new_status:UserStatus) -> None:
        entity = self.repository.find_by_id(user_id)
        if entity is None:
            raise ValueError("El usuario no existe")
        validate_status_transition(entity.status, new_status)
        entity.status = new_status
        self.repository.save(entity)
