from datetime import datetime
from uuid import UUID

from pydantic import (
    BaseModel,
    ConfigDict,
    EmailStr,
    Field,
    field_validator,
)

from .models import AdminStatus


class RequestSchema(BaseModel):
    model_config = ConfigDict(extra="forbid")


class AdminBase(RequestSchema):
    names: str = Field(min_length=1, max_length=50)
    surnames: str = Field(min_length=1, max_length=50)
    email: EmailStr = Field(max_length=100)

    @field_validator("names", "surnames", "email", mode="before")
    @classmethod
    def normalize_text(cls, value):
        if isinstance(value, str):
            return value.strip()

        return value


class AdminRequest(AdminBase):
    status: AdminStatus = AdminStatus.ACTIVE
    permissions: list[str] = Field(default_factory=list)
    password: str = Field(
        min_length=5,
        max_length=50,
        repr=False,
    )


class AdminUpdate(RequestSchema):
    names: str = Field(min_length=1, max_length=50)
    surnames: str = Field(min_length=1, max_length=50)
    status: AdminStatus | None = None

    @field_validator("names", "surnames", mode="before")
    @classmethod
    def normalize_text(cls, value):
        if isinstance(value, str):
            return value.strip()

        return value


class AdminResponse(AdminBase):
    model_config = ConfigDict(from_attributes=True)

    id: UUID
    status: AdminStatus
    created_at: datetime
    updated_at: datetime
