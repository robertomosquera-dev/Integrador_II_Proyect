from typing import Literal
from pydantic import BaseModel, ConfigDict, EmailStr, Field


class CredentialsRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    email: EmailStr = Field(max_length=100)
    password: str = Field(
        min_length=1,
        max_length=50,
        repr=False,
    )


class UserLoginRequest(CredentialsRequest):
    mac_id: str = Field(min_length=1, max_length=50)


class AdminLoginRequest(CredentialsRequest):
    pass


class LoginResponse(BaseModel):
    access_token: str
    token_type: Literal["bearer"] = "bearer"


class PublicJWK(BaseModel):
    kty: Literal["RSA"] = "RSA"
    kid: str
    use: Literal["sig"] = "sig"
    alg: Literal["RS256"] = "RS256"
    n: str
    e: str


class JWKSResponse(BaseModel):
    keys: list[PublicJWK]
