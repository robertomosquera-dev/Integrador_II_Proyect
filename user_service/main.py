from fastapi import FastAPI
from permissions.router import router as permission_router
from middleware import handle_errors
app = FastAPI()
app.middleware("http")(handle_errors)

app.include_router(permission_router,prefix="/permission")

