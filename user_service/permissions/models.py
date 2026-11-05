from database import Base
from sqlalchemy import String,Uuid,Enum as SQLEnum
from sqlalchemy.orm import Mapped,mapped_column
from uuid import UUID
from enum import Enum

class PermissionTarget(Enum):
    ADMIN = "admin"
    USER = "user"


class PermissionEntity(Base):
    __tablename__ = "permissions"

    id: Mapped[UUID] = mapped_column(
        Uuid,
        primary_key=True,
    )

    name: Mapped[str] = mapped_column(
        String(255),
        nullable=False,
        unique=True,
    )

    target: Mapped[PermissionTarget] = mapped_column(
        SQLEnum(PermissionTarget, name="permission_target"),
        nullable=False,
    )