from uuid import UUID

from .models import PermissionTarget
from pydantic import BaseModel, Field, ConfigDict


class PermissionResponse(BaseModel):
    model_config = ConfigDict(
        from_attributes=True,
    )
    id: UUID
    name: str = Field(max_length=225)
    target: PermissionTarget

class FindPermission(BaseModel):
    permission: list[str]