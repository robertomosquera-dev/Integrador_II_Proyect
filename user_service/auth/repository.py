from sqlalchemy import select
from sqlalchemy.orm import Session
from users.models import UserEntity
from .models import DeviceChangeRequest


class DeviceChangeRepository:
    def __init__(self, session: Session):
        self.session = session

    def save(self, request: DeviceChangeRequest):
        self.session.add(request)
        self.session.flush()
        return request

    def find_locked(self, verifier: str):
        return self.session.scalar(
            select(DeviceChangeRequest)
            .where(DeviceChangeRequest.credential_hash == verifier)
            .with_for_update()
            .execution_options(populate_existing=True)
        )

    def lock_user(self, user_id):
        return self.session.scalar(
            select(UserEntity).where(UserEntity.id == user_id)
            .with_for_update().execution_options(populate_existing=True)
        )
