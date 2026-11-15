from typing import Literal

from sqlalchemy import select
from sqlalchemy.orm import Session
from uuid import UUID

from .exceptions import ExceptionPermissionsPrincipalTypes
from .models import PermissionEntity, PermissionTarget
from users.models import UserPermissionEntity
from admins.models import AdminPermissionEntity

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

    def assign_to_admin(
            self,
            admin_id: UUID,
            permission_id: UUID,
    ) -> None:
        assignment = AdminPermissionEntity(
            admin_id=admin_id,
            permission_id=permission_id,
        )

        self.session.add(assignment)
        self.session.flush()

    def assign_to_user_all(
            self,
            user_id: UUID
    ) -> None:
        statement = (
            select(PermissionEntity).where(PermissionEntity.target == PermissionTarget.USER)
        )
        permissions = list(self.session.execute(statement).scalars().all())
        user_permissions = [
            UserPermissionEntity(
                user_id=user_id,
                permission_id=permission.id,
            )
            for permission in permissions
        ]
        self.session.add_all(user_permissions)
        self.session.flush()

    #Confusion xd
    def find_permissions_by_id(
            self,
            _id: UUID,
            principal: Literal["admin", "user"],
    ) -> list[str]:

        if principal == "admin":
            statement = (
                select(PermissionEntity.name)
                .join(
                    AdminPermissionEntity,PermissionEntity.id== AdminPermissionEntity.permission_id,
                )
                .where(AdminPermissionEntity.admin_id == _id)
            )
        elif principal == "user":
            statement = (
                select(PermissionEntity.name)
                .join(
                    UserPermissionEntity,PermissionEntity.id== UserPermissionEntity.permission_id,
                )
                .where(UserPermissionEntity.user_id == _id)
            )
        else:
            raise ExceptionPermissionsPrincipalTypes()

        return list(self.session.scalars(statement).all())
