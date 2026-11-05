from sqlalchemy import select
from sqlalchemy.orm import Session

from .models import PermissionEntity

class PermissionRepository:
    def __init__(self, session: Session):
        self.session = session

    def find_by_name(self, name: str) -> PermissionEntity | None:
        statement = select(PermissionEntity).where(PermissionEntity.name == name)
        return self.session.execute(statement).scalar_one_or_none()

    def find_by_names(self,names: list) -> list[PermissionEntity] :
        statement = (select(PermissionEntity).where(PermissionEntity.name.in_(names)))
        result = self.session.execute(statement).scalars().all()
        return list(result)