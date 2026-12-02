from typing import Literal
from uuid import UUID

from exception_handlers import ExceptionHandlers

class ExceptionPermissionsPrincipalTypes(ExceptionHandlers):
    status_code = 500
    def __init__(
            self,
            message = "Este tipo de usuario no exite en los permisos"
    ):
        super().__init__(message)

class PermissionNotFoundError(ExceptionHandlers):
    status_code = 404
    def __init__(
            self,
            field: Literal["id", "name"],
            value: UUID | str
    ) -> None:
        super().__init__(f"No se encontró un permiso con {field}={value}")


class MissingPermissionsError(ExceptionHandlers):
    status_code = 404
    def __init__(
            self,
            message: str = "Uno o más permisos no existen"
    ) -> None:
        super().__init__(message)