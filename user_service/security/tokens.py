import os
from uuid import UUID,uuid4

import jwt
from datetime import datetime, timedelta, timezone
from typing import Literal
from .keys import load_private_key,load_public_key
from pathlib import Path
from dotenv import load_dotenv
from .schemas import AccessTokenPayload

env_path = Path(__file__).resolve().parent.parent / ".env"
env_local_path = Path(__file__).resolve().parent.parent / ".env.local"

if env_local_path.exists():
    load_dotenv(env_local_path)
else:
    load_dotenv(env_path)

ALGORITHM = "RS256"
ISSUER = os.environ["ISSUER"]
AUDIENCE = os.environ["AUDIENCE"]
ACCESS_TOKEN_MINUTES = os.environ["ACCESS_TOKEN_MINUTES"]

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