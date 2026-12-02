from fastapi import FastAPI
from admins.router import router as admin_router
from auth.router import jwks_router, router as auth_router
from permissions.router import router as permission_router
from users.router import router as user_router
from middleware import handle_errors, handle_token
from fastapi.middleware.cors import CORSMiddleware
from cache import lifespan
app = FastAPI(lifespan=lifespan)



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
