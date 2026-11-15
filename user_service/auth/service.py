from uuid import UUID
import cv2
import numpy as np
from biometrics.landing_models import detector,reconocedor
from biometrics.utils import generar_embedding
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
from .schemas import LoginRequest

DUMMY_PASSWORD_HASH = hash_password("clave-ficticia-de-comprobacion")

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

        # =====================================
        # 1. PRUEBA DE VIDA (PENDIENTE)
        # =====================================

        # Aquí integraremos MiniFASNetV2 + MediaPipe
        # para evaluar el video.
        #
        # Por ahora NO está implementada.
        # No habilitar registro biométrico real
        # hasta completar esta validación.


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
        escala = min(1.0,640/max(alto,ancho))
        if escala < 1 :
            image = cv2.resize(
                image,None,
                fx=escala,fy=escala,
                interpolation=cv2.INTER_AREA,
            )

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

        return save_user

    def login(self, request: LoginRequest) -> str:

        entity : UserEntity | AdminEntity |  None = None

        match request.principal_type:
            case "user" :
                entity = self.user_validate(
                    str(request.email),
                    request.password,
                )
            case "admin":
                entity = self.admin_validate(
                    str(request.email),
                    request.password,
                )
            case _:
                raise AuthenticationError("No se pudo iniciarse: Tipo de usuario no encontrado")

        if entity is None:
            raise AuthenticationError("No se pudo iniciarse: Usuario no encontrado")

        subject_id = entity.id

        if not isinstance(subject_id, UUID):
            raise RuntimeError("La cuenta recuperada no tiene un UUID válido")

        permissions = self.permission_repository.find_permissions_by_id(
            subject_id,
            request.principal_type,
        )

        return create_access_token(
            subject=subject_id,
            principal_type=request.principal_type,
            names=f"{entity.names} {entity.surnames}",
            permissions=permissions,
        )

    def user_validate(
            self,
            email: str,
            password_login: str,
    ) -> UserEntity:
        user = self.user_repository.find_by_email(email)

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
