from notifications import events as notification_events
from sqlalchemy import select
from datetime import datetime,timezone,timedelta
from uuid import UUID
from .models import UserEntity, UserStatus, CodeType, UserCodeVerificationEntity
from .repository import UserRepository, CodeRepository
from .schemas import UserRequest, UserResponse, UserUpdate,UserCode
from common.mapping import update_attributes
from .states import validate_status_transition
from permissions.service import PermissionService
from security.passwords import hash_password
import random
import secrets

class UserService:
    def __init__(
            self,
            repository: UserRepository,
            permission_service: PermissionService,
            code_repository: CodeRepository,
    ):
        self.repository = repository
        self.permission_service = permission_service
        self.code_repository = code_repository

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

        code = UserCode(
            user_id=saved_user.id,
            code=str(random.randint(10000, 99999)),
            type=CodeType.VERIFIED,
            is_used=True
        )

        code = self.code_repository.save(
            UserCodeVerificationEntity(
                **code.model_dump(),
                expires_at= datetime.now(timezone.utc) + timedelta(minutes=5)
            )
        )

        notification_events.verification(self.repository.session, saved_user.id, code.id, "ACTIVATION", code.code, code.expires_at)

        return UserResponse.model_validate(saved_user)

    def activate_user(self, user_id: UUID,code:str) -> bool:
        code = self.code_repository.find_by_code(user_id,code)

        if code is None:
            raise ValueError("No se encontro el codigo relacionado al usuario")

        if code.expires_at <= datetime.now(timezone.utc):
            raise ValueError("El codigo de verificacion a expirado")

        user = self.repository.session.scalar(select(UserEntity).where(UserEntity.id == code.user_id).with_for_update())

        if user is None:
            raise ValueError("El usuario no existe")
        if user.status == UserStatus.ACTIVE:
            return True
        if user.status != UserStatus.INACTIVE:
            raise ValueError("No se puede activar un usuario bloqueado o suspendido")

        user.status = UserStatus.ACTIVE

        code.is_used=False

        self.repository.save(user)

        self.code_repository.save(code)
        notification_events.activated(self.repository.session, user.id, code.id)

        return True

    def regenerate_activation_code(self, user_id: UUID) -> None:
        user = self.repository.find_by_id(user_id)
        if user is None:
            raise ValueError("El usuario no existe")
        if user.status != UserStatus.INACTIVE:
            raise ValueError("La cuenta no está pendiente de activación")
        code = str(secrets.randbelow(90000) + 10000)
        while self.code_repository.find_by_code(user_id, code) is not None:
            code = str(secrets.randbelow(90000) + 10000)
        self.code_repository.delete_activation_codes(user_id)
        code_data = UserCode(user_id=user_id, code=code, type=CodeType.VERIFIED, is_used=True)
        saved_code = self.code_repository.save(UserCodeVerificationEntity(
            **code_data.model_dump(),
            expires_at=datetime.now(timezone.utc) + timedelta(minutes=5),
        ))
        notification_events.verification(self.repository.session, user.id, saved_code.id, "ACTIVATION", saved_code.code, saved_code.expires_at)

    def list_users(self, page: int, size: int, query: str):
        from .schemas import UserPage
        rows, total = self.repository.find_page(page, size, query.strip())
        return UserPage(content=[UserResponse.model_validate(row) for row in rows], page=page,
                        size=size, totalElements=total, totalPages=(total + size - 1) // size)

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
