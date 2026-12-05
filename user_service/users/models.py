from datetime import datetime
from uuid import UUID, uuid7

from database import Base
from enum import Enum
from sqlalchemy import (
    String,
    DateTime,
    Uuid,
    Enum as SQLEnum,
    func,
    UniqueConstraint,
    ForeignKey, CheckConstraint, REAL, Boolean
)
from sqlalchemy.dialects.postgresql import ARRAY
from sqlalchemy.orm import Mapped,mapped_column

class UserStatus(Enum):
    ACTIVE = 'active'
    INACTIVE = 'inactive'
    SUSPENDED = 'suspended'
    BLOCKED = 'blocked'

class DocumentType(Enum):
    PASSPORT = 'passport'
    DNI = 'dni'

class CodeType(Enum):
    CHANGE_MAC = "change_mac"
    VERIFIED = "verified"

class UserCodeVerificationEntity(Base):
    __tablename__ = "user_code_verification"

    __table_args__ = (
        UniqueConstraint("user_id", "code", name="uq_user_code_per_user"),
    )

    id: Mapped[UUID] = mapped_column(
        Uuid,
        primary_key=True,
        default=uuid7
    )

    user_id: Mapped[UUID] = mapped_column(
        Uuid,
        ForeignKey("users.id", ondelete="CASCADE"),
        nullable=False
    )

    code: Mapped[str] = mapped_column(
        String(5),
        nullable=False,
        index=True
    )

    type: Mapped[CodeType] = mapped_column(
        SQLEnum(CodeType, name='code_type'),
        default=CodeType.VERIFIED,
        nullable=False
    )

    is_used: Mapped[bool] = mapped_column(
        Boolean,
        default=False,
        nullable=False
    )

    expires_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False
    )

    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        server_default=func.now(),
        nullable=False
    )

class UserEntity(Base):

    __tablename__ = "users"

    __table_args__ = (
        UniqueConstraint(
            "document",
            name="uq_users_document"
        ),
        UniqueConstraint(
            "mac_address",
            name="uq_users_mac_address"
        ),
        CheckConstraint(
            "cardinality(embedding) = 128",
            name="ck_users_embedding_size"
        ),
    )


    id:Mapped[UUID] = mapped_column(
        Uuid,
        primary_key=True,
        default=uuid7
    )

    names:Mapped[str] = mapped_column(String(50),nullable=False)

    surnames:Mapped[str] = mapped_column(String(50),nullable=False)

    document_type:Mapped[DocumentType] = mapped_column(
        SQLEnum(DocumentType,name='document_type'),
        default=DocumentType.DNI,
        nullable=False
    )

    document:Mapped[str] = mapped_column(String(10),nullable=False)

    email:Mapped[str] = mapped_column(String(100),nullable=False,unique=True)

    password_hash: Mapped[str] = mapped_column(
        String(255),
        nullable=False,
    )

    phone:Mapped[str] = mapped_column(String(20))

    mac_address:Mapped[str] = mapped_column(String(50),nullable=False)

    registration_context_hash: Mapped[str | None] = mapped_column(String(64), nullable=True)

    registration_context_expires_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)

    embedding : Mapped[list[float]] = mapped_column(
        ARRAY(REAL),
        nullable=False
    )

    status:Mapped[UserStatus] = mapped_column(
        SQLEnum(UserStatus,name='user_status'),
        default=UserStatus.INACTIVE
    )

    created_at:Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        server_default=func.now(),
        nullable=False
    )

    updated_at:Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        server_default=func.now(),
        onupdate=func.now(),
        nullable=False
    )

class UserPermissionEntity(Base):
    __tablename__ = "user_permissions"

    user_id: Mapped[UUID] = mapped_column(
        Uuid,
        ForeignKey("users.id"),
        primary_key=True,
    )

    permission_id: Mapped[UUID] = mapped_column(
        Uuid,
        ForeignKey("permissions.id"),
        primary_key=True,
    )
