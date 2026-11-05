from uuid import UUID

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
