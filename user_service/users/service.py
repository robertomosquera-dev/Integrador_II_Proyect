from uuid import UUID
from .models import UserEntity, UserStatus
from .repository import UserRepository
from .schemas import UserRequest, UserResponse, UserUpdate
from common.mapping import update_attributes
from .states import validate_status_transition

class UserService:
    def __init__(self,repository: UserRepository):
        self.repository = repository

    def save_user(
            self,
            user: UserRequest
    ) -> UserResponse:
        entity = UserEntity(
            **user.model_dump(exclude={"password"}),
            password_hash=user.password
        )
        saved_user = self.repository.save(entity)
        return UserResponse.model_validate(saved_user)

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