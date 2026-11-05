from database import Base
from sqlalchemy import String,Uuid
from sqlalchemy.orm import Mapped,mapped_column
from uuid import UUID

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