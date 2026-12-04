from datetime import datetime
from uuid import UUID
from .models import CodeType

from pydantic import (
    BaseModel,
    ConfigDict,
    EmailStr,
    Field,
    field_validator,
)

from .models import DocumentType, UserStatus


class RequestSchema(BaseModel):
    model_config = ConfigDict(extra="forbid")


class UserBase(RequestSchema):
    names: str = Field(min_length=1, max_length=50)
    surnames: str = Field(min_length=1, max_length=50)
    email: EmailStr = Field(max_length=100)
    phone: str = Field(min_length=1, max_length=20)
    mac_address: str = Field(min_length=1, max_length=50)
    document_type: DocumentType = DocumentType.DNI
    document: str = Field(min_length=1, max_length=10)

    @field_validator(
        "email",
        "phone",
        "mac_address",
        "surnames",
        "names",
        "document",
        mode="before",
    )
    @classmethod
    def normalize_text(cls, value):
        if isinstance(value, str):
            return value.strip()

        return value


class UserRequest(UserBase):
    password: str = Field(
        min_length=5,
        max_length=50,
        repr=False,
    )


class UserUpdate(RequestSchema):
    names: str | None = Field(
        default=None,
        min_length=1,
        max_length=50,
    )
    surnames: str | None = Field(
        default=None,
        min_length=1,
        max_length=50,
    )
    phone: str | None = Field(
        default=None,
        min_length=1,
        max_length=20,
    )

    @field_validator("names", "surnames", "phone", mode="before")
    @classmethod
    def normalize_text(cls, value):
        if isinstance(value, str):
            return value.strip()

        return value


class UserResponse(UserBase):
    model_config = ConfigDict(from_attributes=True)

    id: UUID
    status: UserStatus
    created_at: datetime
    updated_at: datetime


class UserCode(BaseModel):
    user_id: UUID
    code: str
    type: CodeType
    is_used:bool

class UserPage(BaseModel):
    content: list[UserResponse]
    page: int
    size: int
    totalElements: int
    totalPages: int
