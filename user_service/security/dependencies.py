from fastapi import Request, HTTPException
from typing import Literal

from security.schemas import AccessTokenPayload


def require_access(
    principal_type: Literal["user", "admin"],
    permission: str,
):
    def check(request: Request) -> None:
        principal: AccessTokenPayload | None = getattr(
            request.state, "principal", None
        )

        if principal is None:
            raise HTTPException(
                status_code=401,
                detail="Se requiere autenticación",
                headers={"WWW-Authenticate": "Bearer"},
            )

        if (
            principal.principal_type != principal_type
            or permission not in principal.permissions
        ):
            raise HTTPException(
                status_code=403,
                detail="No tienes permiso para realizar esta operación",
            )

    return check