from uuid import UUID
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field


class AccessTokenPayload(BaseModel):
    model_config = ConfigDict(strict=True)

    sub: str
    jti: str
    principal_type: Literal["user", "admin"]
    names: str = Field(min_length=1)
    permissions: list[str]
    iss: str
    aud: str
    iat: int
    exp: int

    @property
    def subject_id(self) -> UUID:
        return UUID(self.sub)