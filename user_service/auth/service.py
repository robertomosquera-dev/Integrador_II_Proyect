import logging
from uuid import UUID
from typing import Literal
from biometrics import identity
from biometrics.liveness import require_liveness, validate_size
from admins.models import AdminEntity, AdminStatus
from admins.repository import AdminRepository
from admins.schemas import AdminRequest, AdminResponse
from admins.service import AdminService
from permissions.repository import PermissionRepository
from security.passwords import hash_password, verify_password
from security.tokens import create_access_token
from users.models import UserEntity, UserStatus
from users.repository import UserRepository
from users.schemas import UserRequest, UserResponse
from users.service import UserService

from .exceptions import AuthenticationError
from .device_change import DeviceChangeService
from .schemas import AdminLoginRequest, UserLoginRequest, DeviceChangeRequired, RegistrationActivationRequest

DUMMY_PASSWORD_HASH = hash_password("clave-ficticia-de-comprobacion")
log = logging.getLogger("uvicorn.error.auth")

class AuthService:
    def __init__(
        self,
        user_repository: UserRepository,
        admin_repository: AdminRepository,
        admin_service: AdminService,
        permission_repository: PermissionRepository,
        user_service: UserService,
    ):
        self.user_repository = user_repository
        self.admin_repository = admin_repository
        self.permission_repository = permission_repository
        self.admin_service = admin_service
        self.user_service = user_service

    def register_admin(self,request:AdminRequest) -> AdminResponse:
        admin = self.admin_service.save_admin(request)
        return AdminResponse.model_validate(admin)

    def register_user(
        self,
        request: UserRequest,
        face: bytes,
        face_video: bytes,
    ) -> UserResponse:

        validate_size(face)
        frames = require_liveness(face_video)
        threshold = identity.identity_threshold()
        try:
            embedding = identity.photo_embedding(face)
        except ValueError as error:
            raise identity.InvalidCapture(f'{error}. Repite la captura.') from error
        if not identity.capture_matches(frames, embedding, threshold):
            raise identity.InvalidCapture('La foto y el video deben mostrar a la misma persona. Repite la captura.')
        save_user = self.user_service.save_user(user=request, embedding=embedding.ravel().tolist())

        if save_user is None:
            raise AuthenticationError("No se pudo crear correctamente al usuario")

        return save_user

    def login_face_user(
            self,
            mac_id:str,
            face: bytes,
            face_video: bytes,
            jti:str
    ) -> str:

        validate_size(face)
        frames = require_liveness(face_video)
        user = self.user_repository.find_by_mac(mac_id)
        if user is None or user.status != UserStatus.ACTIVE:
            raise AuthenticationError("No se pudo iniciar sesión")

        threshold = identity.identity_threshold()
        try:
            reference = identity.template(user.embedding)
            photo = identity.photo_embedding(face)
        except ValueError as error:
            raise AuthenticationError("No se pudo iniciar sesión") from error

        if not (identity.matches(reference, photo, threshold)
                and identity.capture_matches(frames, reference, threshold)):
            log.warning('[AUTH] Login facial: comparación de identidad rechazada')
            raise AuthenticationError("No se pudo iniciar sesión")

        permissions = self.permission_repository.find_permissions_by_id(user.id, "user")
        return create_access_token(
            subject=user.id,
            principal_type="user",
            names=f"{user.names} {user.surnames}",
            permissions=permissions,
            jti=jti,
            email=user.email,
        )

    def activate_registration(self, user_id: UUID, request: RegistrationActivationRequest) -> tuple[str, str]:
        user = self.user_service.activate_user(
            user_id, request.code, registration_token=request.registration_token, mac_id=request.mac_id
        )
        return self._create_login_token(user, "user"), user.email

    def login_user(self, request: UserLoginRequest, jti: str) -> str | DeviceChangeRequired:
        entity = self.user_validate(
            request.document,
            request.password,
        )
        if entity.mac_address != request.mac_id:
            return DeviceChangeService(self.user_repository.session).create(entity, request.mac_id)
        return self._create_login_token(entity, "user", jti=jti)

    def login_admin(self, request: AdminLoginRequest) -> str:
        entity = self.admin_validate(str(request.email), request.password)
        return self._create_login_token(entity, "admin")

    def _create_login_token(
        self,
        entity: UserEntity | AdminEntity,
        principal_type: Literal["user", "admin"],
        jti: str | None = None,
    ) -> str:
        subject_id = entity.id

        if not isinstance(subject_id, UUID):
            raise RuntimeError("La cuenta recuperada no tiene un UUID válido")

        permissions = self.permission_repository.find_permissions_by_id(
            subject_id,
            principal_type,
        )

        return create_access_token(
            subject=subject_id,
            principal_type=principal_type,
            names=f"{entity.names} {entity.surnames}",
            permissions=permissions,
            jti=jti,
            email=entity.email,
        )

    def user_validate(
            self,
            document: str,
            password_login: str,
    ) -> UserEntity:
        user = self.user_repository.find_by_document(document)

        if user is None:
            verify_password(password_login, DUMMY_PASSWORD_HASH)
            raise AuthenticationError("No se pudo iniciar sesión: La contraseña o el correo no son correctos")

        self.validate_password(
            password_login,
            user.password_hash,
        )

        if user.status != UserStatus.ACTIVE:
            raise AuthenticationError("No se pudo iniciar sesión: Usuario inabilitado")

        return user

    def admin_validate(
            self,
            email: str,
            password_login: str,
    ) -> AdminEntity:
        admin = self.admin_repository.find_by_email(email)

        if admin is None:
            verify_password(password_login, DUMMY_PASSWORD_HASH)
            raise AuthenticationError("No se pudo iniciar sesión: La contraseña o el correo no son correctos")

        self.validate_password(
            password_login,
            admin.password_hash,
        )

        if admin.status != AdminStatus.ACTIVE:
            raise AuthenticationError("No se pudo iniciar sesión: Usuario inabilitado")

        return admin

    @staticmethod
    def validate_password(
            password_login: str,
            password_hash: str,
    ) -> None:
        if not verify_password(password_login, password_hash):
            raise AuthenticationError("No se pudo iniciar sesión")
