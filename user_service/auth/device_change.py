import hashlib
import secrets
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from uuid import UUID, uuid4
from notifications import events as notification_events

from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session
import config
from security.passwords import hash_password, verify_password
from users.models import UserStatus
from .models import DeviceChangeRequest
from .repository import DeviceChangeRepository
from .schemas import DeviceChangeRequired


def credential_hash(credential: str) -> str:
    return hashlib.sha256(credential.encode()).hexdigest()


def generate_code() -> tuple[str, str]:
    code = f'{secrets.randbelow(1_000_000):06d}'
    return code, hash_password(code)


@dataclass
class ChangeResult:
    status_code: int
    body: dict
    user_id: UUID | None = None


def failure(status: int, message: str) -> ChangeResult:
    return ChangeResult(status, {'code': status, 'isError': True, 'message': message})


class DeviceChangeService:
    def __init__(self, session: Session):
        self.repository = DeviceChangeRepository(session)

    def create(self, user, new_device: str) -> DeviceChangeRequired:
        credential = secrets.token_urlsafe(32)
        expires = datetime.now(timezone.utc) + timedelta(minutes=10)
        self.repository.save(DeviceChangeRequest(
            user_id=user.id, old_device=user.mac_address, new_device=new_device,
            expires_at=expires, credential_hash=credential_hash(credential),
        ))
        return DeviceChangeRequired(temporary_credential=credential, expires_at=expires)

    def finish(self, request, status):
        request.status = status
        request.credential_hash = None
        request.code_hash = None
        self.repository.save(request)

    def validate(self, request, expected_status, now):
        if request is None:
            return failure(401, 'Solicitud inválida o no disponible')
        if request.expires_at <= now:
            self.finish(request, 'expired')
            return failure(410, 'Solicitud vencida')
        if request.status != expected_status:
            return failure(409, 'La solicitud no está en el estado esperado')
        return None

    def request_code(self, credential: str) -> ChangeResult:
        try:
            expose = config.device_change_expose_code()
        except ValueError:
            return failure(503, 'Configuración de desarrollo no permitida')
        request = self.repository.find_locked(credential_hash(credential))
        now = datetime.now(timezone.utc)
        error = self.validate(request, 'pending', now)
        if error:
            return error
        user = self.repository.lock_user(request.user_id)
        if user is None or user.status != UserStatus.ACTIVE or user.mac_address != request.old_device:
            self.finish(request, 'cancelled')
            return failure(409, 'La solicitud ya no corresponde a la cuenta')
        now = datetime.now(timezone.utc)
        if request.expires_at <= now:
            self.finish(request, 'expired')
            return failure(410, 'Solicitud vencida')
        code, verifier = generate_code()
        request.code_hash = verifier
        request.code_expires_at = min(now + timedelta(minutes=5), request.expires_at)
        request.status = 'awaiting_verification'
        request.notification_generation = uuid4()
        self.repository.save(request)
        notification_events.verification(self.repository.session, user.id, request.notification_generation,
                                         'DEVICE_CHANGE', code, request.code_expires_at)
        body = {'status': 'awaiting_verification'}
        if expose:
            body['development_code'] = code
        return ChangeResult(200, body)

    def confirm(self, credential: str, code: str) -> ChangeResult:
        request = self.repository.find_locked(credential_hash(credential))
        now = datetime.now(timezone.utc)
        error = self.validate(request, 'awaiting_verification', now)
        if error:
            return error
        if request.code_expires_at is None or request.code_expires_at <= now:
            self.finish(request, 'expired')
            return failure(410, 'Código vencido')
        if request.attempts >= 5:
            self.finish(request, 'locked')
            return failure(429, 'Se agotaron los intentos')
        if request.code_hash is None or not verify_password(code, request.code_hash):
            request.attempts += 1
            if request.attempts >= 5:
                self.finish(request, 'locked')
                return failure(429, 'Se agotaron los intentos')
            self.repository.save(request)
            return failure(400, 'Código incorrecto')
        user = self.repository.lock_user(request.user_id)
        if user is None or user.status != UserStatus.ACTIVE or user.mac_address != request.old_device:
            self.finish(request, 'cancelled')
            return failure(409, 'La solicitud ya no corresponde a la cuenta')
        now = datetime.now(timezone.utc)
        if request.expires_at <= now or request.code_expires_at <= now:
            self.finish(request, 'expired')
            return failure(410, 'Solicitud o código vencido')
        try:
            with self.repository.session.begin_nested():
                user.mac_address = request.new_device
                self.finish(request, 'completed')
        except IntegrityError:
            self.finish(request, 'cancelled')
            return failure(409, 'No se puede asignar el dispositivo solicitado')
        return ChangeResult(200, {'status': 'completed', 'login_required': True}, user.id)
