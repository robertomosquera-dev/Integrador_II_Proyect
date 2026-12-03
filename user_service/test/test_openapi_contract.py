from main import app


def test_gateway_document_has_one_shared_bearer_scheme_and_preserves_multipart(monkeypatch):
    previous = app.openapi_schema
    app.openapi_schema = None
    monkeypatch.setenv("USER_SERVICE_ROOT_PATH", "/api/user")
    try:
        schema = app.openapi()
        assert schema["servers"] == [{"url": "/api/user"}]
        schemes = schema["components"]["securitySchemes"]
        assert set(schemes) == {"BearerAuth"}
        assert schemes["BearerAuth"]["scheme"] == "bearer"
        assert schema["paths"]["/users/me"]["get"]["security"] == [{"BearerAuth": []}]
        registration = schema["paths"]["/auth/register/user"]["post"]
        assert "multipart/form-data" in registration["requestBody"]["content"]
        assert not registration.get("security")
        assert not schema["paths"]["/auth/login/credentials/user"]["post"].get("security")
    finally:
        app.openapi_schema = previous
