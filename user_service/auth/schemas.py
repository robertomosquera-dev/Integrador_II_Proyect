from pydantic import BaseModel, Field, EmailStr, ConfigDict
class LoginRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    email: EmailStr =  Field(max_length=100)
    password: str = Field(
        min_length=1,
        max_length=50,
        repr=False,
    )