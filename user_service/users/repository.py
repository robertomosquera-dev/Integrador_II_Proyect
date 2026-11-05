from uuid import UUID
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

