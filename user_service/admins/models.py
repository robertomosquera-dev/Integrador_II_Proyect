from datetime import datetime
from enum import Enum
from uuid import UUID, uuid7
from sqlalchemy import (
    DateTime,
    Enum as SQLEnum,
    String,
    Uuid,
    func,
    ForeignKey
)
from sqlalchemy.orm import Mapped, mapped_column

from database import Base


class AdminStatus(Enum):
    ACTIVE = "active"
    INACTIVE = "inactive"


class AdminEntity(Base):
    __tablename__ = "admins"

    id: Mapped[UUID] = mapped_column(
        Uuid,
        primary_key=True,
        default=uuid7,
    )

    names: Mapped[str] = mapped_column(
        String(50),
        nullable=False,
    )

    surnames: Mapped[str] = mapped_column(
        String(50),
        nullable=False,
    )

    email: Mapped[str] = mapped_column(
        String(100),
        nullable=False,
        unique=True,
    )

    password_hash: Mapped[str] = mapped_column(
        String(255),
        nullable=False,
    )

    status: Mapped[AdminStatus] = mapped_column(
        SQLEnum(AdminStatus, name="admin_status"),
        default=AdminStatus.ACTIVE,
        nullable=False,
    )

    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        server_default=func.now(),
        nullable=False,
    )

    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        server_default=func.now(),
        onupdate=func.now(),
        nullable=False,
    )

class AdminPermissionEntity(Base):
    __tablename__ = "admin_permissions"

    admin_id: Mapped[UUID] = mapped_column(
        Uuid,
        ForeignKey("admins.id"),
        primary_key=True,
    )

    permission_id: Mapped[UUID] = mapped_column(
        Uuid,
        ForeignKey("permissions.id"),
        primary_key=True,
    )