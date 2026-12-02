from pydantic import BaseModel


class ExceptionHandlers(Exception):
    status_code : int = 500
    pass

class ErrorResponse(BaseModel):
    code : int
    isError : bool = True
    message : str = ""