from uuid import UUID

from sqlalchemy import select
from sqlalchemy.orm import Session

from .models import AdminEntity


class AdminRepository:
    def __init__(self, session: Session):
        self.session = session

    def save(self, admin: AdminEntity) -> AdminEntity:
        self.session.add(admin)
        self.session.flush()
        return admin

    def find_by_id(self, admin_id: UUID) -> AdminEntity | None:
        return self.session.get(AdminEntity, admin_id)

    def find_by_email(self, email: str) -> AdminEntity | None:
        statement = select(AdminEntity).where(
            AdminEntity.email == email,
        )

        return self.session.execute(statement).scalar_one_or_none()
