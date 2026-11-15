from uuid import UUID
from sqlalchemy import select
from sqlalchemy.orm import Session
from users.models import UserEntity

class UserRepository:
    def __init__(self,session: Session):
        self.session = session

    def save(self, user: UserEntity) -> UserEntity:
        self.session.add(user)
        self.session.flush()
        return user

    def find_by_id(self, user_id: UUID) -> UserEntity | None:
        return self.session.get(UserEntity, user_id)

    def find_by_email(self, email: str) -> UserEntity | None:
        statement = select(UserEntity).where(UserEntity.email == email)
        return self.session.execute(statement).scalars().one_or_none()

    def find_by_mac(self, mac:str) -> UserEntity | None:
        statement = select(UserEntity).where(UserEntity.mac_address == mac)
        return self.session.execute(statement).scalars().one_or_none()

