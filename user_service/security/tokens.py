from uuid import UUID,uuid4

import jwt
from datetime import datetime, timedelta, timezone
from typing import Literal
from .keys import load_private_key,load_public_key
from config import require_setting
from .schemas import AccessTokenPayload

ALGORITHM = "RS256"
ISSUER = require_setting("ISSUER")
AUDIENCE = require_setting("AUDIENCE")
ACCESS_TOKEN_MINUTES = require_setting("ACCESS_TOKEN_MINUTES")

def create_access_token(
    subject: UUID,
    principal_type: Literal["user", "admin"],
    names: str,
    permissions: list[str],
    jti:str | None= None,
    email: str | None = None
) -> str:
    now = datetime.now(timezone.utc)
    payload = {
        "sub": str(subject),
        "jti": str(uuid4()) if jti is None else jti,
        "principal_type": principal_type,
        "names": names,
        "permissions": permissions,
        "iss": ISSUER,
        "aud": AUDIENCE,
        "iat": now,
        "exp": now + timedelta(
            minutes=int(ACCESS_TOKEN_MINUTES),
        ),
    }
    if email is not None:
        payload["email"] = email
    return jwt.encode(
        payload,
        load_private_key(),
        algorithm=ALGORITHM,
    )

def verify_access_token(token: str) -> AccessTokenPayload:
    payload = jwt.decode(
        token,
        load_public_key(),
        algorithms=[ALGORITHM],
        issuer=ISSUER,
        audience=AUDIENCE,
        options={
            "require":[
                "sub",
                "jti",
                "principal_type",
                "permissions",
                "iss",
                "aud",
                "iat",
                "exp",
            ]
        }
    )
    return AccessTokenPayload.model_validate(payload)