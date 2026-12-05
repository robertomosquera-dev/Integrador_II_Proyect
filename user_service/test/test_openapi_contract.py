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
        activation = schema["paths"]["/auth/users/{user_id}/verify"]["patch"]
        assert not activation.get("security")
        assert "application/json" in activation["requestBody"]["content"]
        assert activation["responses"]["200"]["content"]["application/json"]["schema"] == {
            "$ref": "#/components/schemas/UserLoginResponse"
        }
        assert "204" in activation["responses"]
        assert not schema["paths"]["/auth/login/credentials/user"]["post"].get("security")
    finally:
        app.openapi_schema = previous
