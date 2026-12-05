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
import hashlib
import secrets

def _registration_digest(token: str, device: str) -> str:
    return hashlib.sha256(f"{token}:{device}".encode()).hexdigest()


def start_registration_context(user: UserEntity) -> tuple[str, datetime]:
    token = secrets.token_urlsafe(32)
    expires_at = datetime.now(timezone.utc) + timedelta(minutes=30)
    user.registration_context_hash = _registration_digest(token, user.mac_address)
    user.registration_context_expires_at = expires_at
    return token, expires_at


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
            code=str(secrets.randbelow(90000) + 10000),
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

    def _lock_user(self, user_id: UUID) -> UserEntity | None:
        return self.repository.session.scalar(
            select(UserEntity).where(UserEntity.id == user_id).with_for_update()
            .execution_options(populate_existing=True)
        )

    def activate_user(
        self, user_id: UUID, code: str, *, registration_token: str | None = None, mac_id: str | None = None
    ) -> UserEntity:
        user = self._lock_user(user_id)
        challenge = self.code_repository.find_by_code(user_id, code)
        if user is None or challenge is None or challenge.type != CodeType.VERIFIED:
            raise ValueError("No se encontro el codigo relacionado al usuario")

        now = datetime.now(timezone.utc)
        if challenge.expires_at <= now:
            raise ValueError("El código de verificación ha expirado")

        if user.status == UserStatus.ACTIVE and registration_token is None:
            return user  # Compatibilidad con la verificación que solo activa.
        if user.status != UserStatus.INACTIVE or not challenge.is_used:
            raise ValueError("La cuenta no está pendiente de activación")
        if registration_token is not None and (
            mac_id != user.mac_address
            or user.registration_context_expires_at is None
            or user.registration_context_expires_at <= now
            or not secrets.compare_digest(
                user.registration_context_hash or "", _registration_digest(registration_token, user.mac_address)
            )
        ):
            raise ValueError("El contexto de registro no es válido o ha expirado")

        user.status = UserStatus.ACTIVE
        user.registration_context_hash = None
        user.registration_context_expires_at = None
        challenge.is_used = False
        self.repository.save(user)
        self.code_repository.save(challenge)
        notification_events.activated(self.repository.session, user.id, challenge.id)
        return user

    def regenerate_activation_code(self, user_id: UUID) -> None:
        user = self._lock_user(user_id)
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
