from config import get_setting
import hmac
from datetime import datetime, timezone
from uuid import UUID
from fastapi import APIRouter, Header, HTTPException
from sqlalchemy import select
from dependencies import DbSessionDep
from users.models import UserEntity, UserCodeVerificationEntity, UserStatus, CodeType
from auth.models import DeviceChangeRequest

router = APIRouter(prefix='/internal/notifications', include_in_schema=False)


def authorize(token):
    expected = get_setting('NOTIFICATION_INTERNAL_TOKEN', '')
    if not expected or not token or not hmac.compare_digest(expected, token):
        raise HTTPException(401, 'Internal authentication required')


@router.get('/recipients/{user_id}')
def recipient(user_id: UUID, session: DbSessionDep,
              x_notification_token: str | None = Header(default=None),
              purpose: str | None = None, challenge_id: UUID | None = None):
    authorize(x_notification_token)
    user = session.get(UserEntity, user_id)
    if user is None:
        raise HTTPException(404, 'Recipient unavailable')
    valid = True
    now = datetime.now(timezone.utc)
    if purpose == 'ACTIVATION':
        challenge = session.get(UserCodeVerificationEntity, challenge_id) if challenge_id else None
        valid = bool(challenge and challenge.user_id == user_id and challenge.type == CodeType.VERIFIED and challenge.is_used
                     and challenge.expires_at > now and user.status == UserStatus.INACTIVE)
    elif purpose == 'DEVICE_CHANGE':
        challenge = session.scalar(select(DeviceChangeRequest).where(
            DeviceChangeRequest.notification_generation == challenge_id,
            DeviceChangeRequest.user_id == user_id)) if challenge_id else None
        valid = bool(challenge and challenge.status == 'awaiting_verification'
                     and challenge.expires_at > now and challenge.code_expires_at is not None and challenge.code_expires_at > now
                     and user.mac_address == challenge.old_device and user.status == UserStatus.ACTIVE)
    elif purpose is not None:
        raise HTTPException(400, 'Unknown purpose')
    return dict(userId=str(user.id), email=user.email, fullName=f'{user.names} {user.surnames}', valid=valid)
