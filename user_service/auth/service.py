import logging
from uuid import UUID
from typing import Literal
import cv2
import numpy as np
from biometrics.liveness import require_liveness, validate_size
from biometrics.landing_models import detector,reconocedor
from biometrics.utils import generar_embedding, redimension_imagen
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
FACE_COSINE_THRESHOLD = 0.50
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

        log.info('[AUTH] Registro facial: validar archivos y prueba de vida')
        validate_size(face)
        require_liveness(face_video)
        log.info('[AUTH] Registro facial: PAD aceptado, procesando fotografía')

        # =====================================
        # 2. DECODIFICAR FOTOGRAFÍA
        # =====================================
        buffer = np.frombuffer(
            face,
            dtype=np.uint8
        )

        image = cv2.imdecode(
            buffer,
            cv2.IMREAD_COLOR
        )

        if image is None:
            raise ValueError("No se puedo cargar correctamente el rosotro")

        # =====================================
        # 3. DETECTAR ROSTRO
        # =====================================

        alto,ancho = image.shape[:2]

        # =====================================
        # 4. REDIMENSIONAMOS LA IMAGEN
        # =====================================

        image = redimension_imagen(alto, ancho,image)

        alto,ancho = image.shape[:2]
        detector.setInputSize((ancho,alto))

        _ , rostros = detector.detect(image)

        if rostros is None or len(rostros) == 0:
            raise ValueError("No se detectó ningún rostro")

        if len(rostros) != 1:
            raise ValueError(
                "Solo se permite un rostro en la imagen"
            )

        rostro = rostros[0]

        # =====================================
        # 5. GENERAR EMBEDDING
        # =====================================

        embedding = generar_embedding(
            image,
            rostro,
            reconocedor
        )

        embedding_list = (
            np.asarray(embedding, dtype=np.float32)
            .reshape(-1)
            .tolist()
        )

        # =====================================
        # 5. GUARDAR USUARIO
        # =====================================

        save_user = self.user_service.save_user(
            user=request,
            embedding=embedding_list
        )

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

        log.info('[AUTH] Login facial: validar archivos y prueba de vida')
        validate_size(face)
        require_liveness(face_video)
        log.info('[AUTH] Login facial: PAD aceptado, comprobando cuenta y fotografía')

        # =====================================
        # 2. BUSCAR AL USUARIO
        # =====================================

        user = self.user_repository.find_by_mac(mac_id)

        if user is None or user.status != UserStatus.ACTIVE:
            log.warning('[AUTH] Login facial: cuenta no encontrada o no activa')
            raise AuthenticationError("No se pudo iniciar sesión")

        if len(user.embedding) != 128:
            log.warning('[AUTH] Login facial: embedding almacenado con dimensión incorrecta')
            raise AuthenticationError("No se pudo iniciar sesión")

        embedding_entity = np.asarray(
            user.embedding,
            dtype=np.float32
        ).reshape(1,128)

        if not np.isfinite(embedding_entity).all():
            log.warning('[AUTH] Login facial: embedding almacenado no finito')
            raise AuthenticationError("No se pudo iniciar sesión")

        # =====================================
        # 3. DECODIFICAR FOTOGRAFÍA
        # =====================================
        if not face:
            raise AuthenticationError("No se pudo iniciar sesión")

        buffer = np.frombuffer(
            face,
            dtype=np.uint8
        )

        image = cv2.imdecode(
            buffer,
            cv2.IMREAD_COLOR
        )

        if image is None:
            log.warning('[AUTH] Login facial: fotografía ilegible')
            raise AuthenticationError("No se pudo iniciar sesión")

        # =====================================
        # 4. DETECTAR ROSTRO
        # =====================================

        alto, ancho = image.shape[:2]

        # =====================================
        # 5. REDIMENSIONAMOS LA IMAGEN
        # =====================================

        image = redimension_imagen(alto, ancho, image)

        alto, ancho = image.shape[:2]
        detector.setInputSize((ancho, alto))

        _, rostros = detector.detect(image)

        if rostros is None or len(rostros) == 0:
            log.warning('[AUTH] Login facial: fotografía sin rostro detectable')
            raise AuthenticationError("No se pudo iniciar sesión")

        if len(rostros) != 1:
            log.warning('[AUTH] Login facial: fotografía con varios rostros')
            raise AuthenticationError("No se pudo iniciar sesión")

        rostro = rostros[0]

        # =====================================
        # 6. GENERAR EMBEDDING
        # =====================================

        embedding = generar_embedding(
            image,
            rostro,
            reconocedor
        )

        embedding = np.asarray(embedding, dtype=np.float32)
        if embedding.size != 128 or not np.isfinite(embedding).all():
            log.warning('[AUTH] Login facial: embedding generado inválido')
            raise AuthenticationError("No se pudo iniciar sesión")
        embedding = embedding.reshape(1, 128)

        similitud = reconocedor.match(
            embedding_entity,
            embedding,
            cv2.FaceRecognizerSF_FR_COSINE
        )

        if not np.isfinite(similitud) or similitud < FACE_COSINE_THRESHOLD:
            log.warning('[AUTH] Login facial: comparación de identidad rechazada')
            raise AuthenticationError("No se pudo iniciar sesión")

        log.info('[AUTH] Login facial: identidad aceptada, preparando token')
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
