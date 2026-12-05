from typing import Literal
from datetime import datetime
from uuid import UUID
from pydantic import BaseModel, ConfigDict, EmailStr, Field
from users.schemas import UserResponse


class CredentialsRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    email: EmailStr = Field(max_length=100)
    password: str = Field(
        min_length=1,
        max_length=50,
        repr=False,
    )


class UserLoginRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    document: str = Field(min_length=1, max_length=10)
    password: str = Field(min_length=1, max_length=50, repr=False)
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

class SessionJWT(BaseModel):
    user_id: UUID
    full_name: str
    jti: str
    expires_at: datetime
    is_revoked: bool = False


class JWKSResponse(BaseModel):
    keys: list[PublicJWK]


class DeviceChangeRequired(BaseModel):
    status: Literal['device_change_required'] = 'device_change_required'
    temporary_credential: str = Field(repr=False)
    expires_at: datetime


class DeviceChangeCodeRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    temporary_credential: str = Field(min_length=43, max_length=43, repr=False)


class DeviceChangeConfirmRequest(DeviceChangeCodeRequest):
    code: str = Field(pattern=r'^[0-9]{6}$', repr=False)


class UserLoginResponse(LoginResponse):
    accountProvisioningStatus: Literal['READY', 'PENDING']


class RegistrationActivationRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    code: str = Field(pattern=r"^[0-9]{5}$", repr=False)
    registration_token: str = Field(pattern=r"^[A-Za-z0-9_-]{43}$", repr=False)
    mac_id: str = Field(min_length=1, max_length=50)


class RegistrationResponse(UserResponse):
    registration_token: str = Field(repr=False)
    registration_expires_at: datetime
    accountProvisioningStatus: Literal['READY', 'PENDING']
