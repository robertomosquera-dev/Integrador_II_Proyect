from config import get_setting
import logging
class _RedactAccessQuery(logging.Filter):
    def filter(self, record):
        if isinstance(record.args, tuple) and len(record.args) == 5:
            args = list(record.args)
            args[2] = str(args[2]).partition('?')[0]
            record.args = tuple(args)
        return True
logging.getLogger('uvicorn.access').addFilter(_RedactAccessQuery())


from fastapi import FastAPI
from admins.router import router as admin_router
from auth.router import jwks_router, router as auth_router
from permissions.router import router as permission_router
from users.router import router as user_router
from middleware import handle_errors, handle_token
from fastapi.middleware.cors import CORSMiddleware
from cache import lifespan
from notifications.router import router as notification_internal_router
app = FastAPI(lifespan=lifespan)
app.include_router(notification_internal_router)



app.middleware("http")(handle_errors)
app.middleware("http")(handle_token)

app.include_router(permission_router,prefix="/permission")
app.include_router(admin_router, prefix="/admins")
app.include_router(user_router, prefix="/users")
app.include_router(auth_router, prefix="/auth")
app.include_router(jwks_router)

# noinspection PyTypeChecker,PyArgumentList
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


_generated_openapi = app.openapi


def _openapi_with_gateway_authentication():
    schema = _generated_openapi()
    public_root = get_setting("USER_SERVICE_ROOT_PATH", "").rstrip("/")
    if public_root:
        schema["servers"] = [{"url": public_root}]
    schemas = schema.setdefault("components", {}).setdefault("securitySchemes", {})
    schemas["BearerAuth"] = {"type": "http", "scheme": "bearer", "bearerFormat": "JWT"}
    public_operations = {
        ("POST", "/auth/register/user"),
        ("POST", "/auth/login/credentials/user"),
        ("POST", "/auth/login/credentials/admin"),
        ("POST", "/auth/login/face"),
        ("PATCH", "/auth/users/{user_id}/verify"),
        ("POST", "/auth/users/{user_id}/activation-code"),
        ("POST", "/auth/device-change/request"),
        ("POST", "/auth/device-change/confirm"),
        ("GET", "/.well-known/jwks.json"),
    }
    for path, path_item in schema.get("paths", {}).items():
        for method, operation in path_item.items():
            if (method.upper(), path) not in public_operations:
                operation["security"] = [{"BearerAuth": []}]
    return schema


app.openapi = _openapi_with_gateway_authentication
