from datetime import datetime, timezone
from types import SimpleNamespace
from uuid import uuid7

import pytest
from pydantic import ValidationError

from admins.models import AdminStatus
from admins.schemas import AdminRequest, AdminResponse, AdminUpdate


def valid_admin_data():
    return {
        "names": "Roberto",
        "surnames": "Mosquera",
        "email": "roberto@example.com",
        "password": "Clave12345",
    }


def test_admin_request_normalizes_text():
    data = valid_admin_data()
    data["names"] = "  Roberto  "
    data["surnames"] = "  Mosquera  "
    data["email"] = "  roberto@example.com  "

    admin = AdminRequest.model_validate(data)

    assert admin.names == "Roberto"
    assert admin.surnames == "Mosquera"
    assert admin.email == "roberto@example.com"


def test_admin_request_preserves_password_spaces():
    data = valid_admin_data()
    data["password"] = "  Clave12345  "

    admin = AdminRequest.model_validate(data)

    assert admin.password == "  Clave12345  "


def test_admin_request_defaults_to_active():
    admin = AdminRequest.model_validate(valid_admin_data())

    assert admin.status == AdminStatus.ACTIVE


def test_admin_request_accepts_inactive_status():
    data = valid_admin_data()
    data["status"] = "inactive"

    admin = AdminRequest.model_validate(data)

    assert admin.status == AdminStatus.INACTIVE


@pytest.mark.parametrize("schema,data", [
    (AdminRequest, {**valid_admin_data(), "status": "unknown"}),
    (AdminUpdate, {"names": "Roberto", "surnames": "Mosquera", "status": "unknown"}),
])
def test_admin_schemas_reject_unknown_status(schema, data):
    with pytest.raises(ValidationError) as error:
        schema.model_validate(data)

    assert any(detail["loc"] == ("status",) for detail in error.value.errors())


@pytest.mark.parametrize(
    ("field", "value", "error_type"),
    [
        ("names", "   ", "string_too_short"),
        ("surnames", "A" * 51, "string_too_long"),
        ("email", "correo-invalido", "value_error"),
        ("password", "1234", "string_too_short"),
    ],
)
def test_admin_request_rejects_invalid_values(field, value, error_type):
    data = valid_admin_data()
    data[field] = value

    with pytest.raises(ValidationError) as error:
        AdminRequest.model_validate(data)

    assert any(
        detail["loc"] == (field,) and detail["type"] == error_type
        for detail in error.value.errors()
    )


def test_admin_request_rejects_client_id():
    data = valid_admin_data()
    data["id"] = uuid7()

    with pytest.raises(ValidationError) as error:
        AdminRequest.model_validate(data)

    assert error.value.errors()[0]["loc"] == ("id",)
    assert error.value.errors()[0]["type"] == "extra_forbidden"


def test_admin_update_normalizes_names():
    admin = AdminUpdate(
        names="  Roberto  ",
        surnames="  Mosquera  ",
    )

    assert admin.names == "Roberto"
    assert admin.surnames == "Mosquera"


@pytest.mark.parametrize(
    ("field", "value"),
    [
        ("email", "otro@example.com"),
        ("password", "OtraClave123"),
    ],
)
def test_admin_update_rejects_protected_fields(field, value):
    data = {
        "names": "Roberto",
        "surnames": "Mosquera",
        field: value,
    }

    with pytest.raises(ValidationError) as error:
        AdminUpdate.model_validate(data)

    assert error.value.errors()[0]["loc"] == (field,)
    assert error.value.errors()[0]["type"] == "extra_forbidden"


def test_admin_response_reads_attributes_and_excludes_password():
    now = datetime.now(timezone.utc)

    entity = SimpleNamespace(
        id=uuid7(),
        names="Roberto",
        surnames="Mosquera",
        email="roberto@example.com",
        password_hash="hash-de-prueba",
        status=AdminStatus.INACTIVE,
        created_at=now,
        updated_at=now,
    )

    response = AdminResponse.model_validate(entity)
    result = response.model_dump()

    assert response.id == entity.id
    assert response.status == AdminStatus.INACTIVE
    assert result["status"] == AdminStatus.INACTIVE
    assert response.created_at == now
    assert "password" not in result
    assert "password_hash" not in result
