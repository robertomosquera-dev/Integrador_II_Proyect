from datetime import datetime
from uuid import UUID, uuid7

from sqlalchemy import CheckConstraint, DateTime, ForeignKey, Integer, String, Uuid
from sqlalchemy.orm import Mapped, mapped_column
from database import Base


class DeviceChangeRequest(Base):
    __tablename__ = 'device_change_requests'
    __table_args__ = (
        CheckConstraint("status IN ('pending','awaiting_verification','completed','expired','locked','cancelled')"),
        CheckConstraint('attempts BETWEEN 0 AND 5'),
    )

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True, default=uuid7)
    user_id: Mapped[UUID] = mapped_column(ForeignKey('users.id', ondelete='CASCADE'), index=True)
    old_device: Mapped[str] = mapped_column(String(50))
    new_device: Mapped[str] = mapped_column(String(50))
    status: Mapped[str] = mapped_column(String(25), default='pending')
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    code_expires_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    credential_hash: Mapped[str | None] = mapped_column(String(64), unique=True)
    code_hash: Mapped[str | None] = mapped_column(String(255))
    notification_generation: Mapped[UUID | None] = mapped_column(Uuid, index=True, unique=True)
    attempts: Mapped[int] = mapped_column(Integer, default=0)
