import pytest
from pydantic import ValidationError

from users.models import DocumentType
from users.schemas import UserRequest, UserUpdate


def valid_user_data():
    return {
        "names": "Roberto",
        "surnames": "Mosquera",
        "email": "roberto@example.com",
        "password": "Clave12345",
        "phone": "999999999",
        "mac_address": "device_01",
        "document": "12345678",
    }


def test_user_request_defaults_to_dni():
    user = UserRequest.model_validate(valid_user_data())

    assert user.document_type == DocumentType.DNI
    assert user.document == "12345678"


def test_user_request_accepts_passport():
    data = valid_user_data()
    data["document_type"] = "passport"
    data["document"] = "AB123456"

    user = UserRequest.model_validate(data)

    assert user.document_type == DocumentType.PASSPORT
    assert user.document == "AB123456"


def test_user_request_normalizes_document():
    data = valid_user_data()
    data["document"] = "  12345678  "

    user = UserRequest.model_validate(data)

    assert user.document == "12345678"


def test_user_request_requires_document():
    data = valid_user_data()
    del data["document"]

    with pytest.raises(ValidationError) as error:
        UserRequest.model_validate(data)

    assert error.value.errors()[0]["loc"] == ("document",)
    assert error.value.errors()[0]["type"] == "missing"


@pytest.mark.parametrize(
    ("field", "value", "error_type"),
    [
        ("document_type", "licencia", "enum"),
        ("document", "   ", "string_too_short"),
        ("document", "12345678901", "string_too_long"),
    ],
)
def test_user_request_rejects_invalid_document(field, value, error_type):
    data = valid_user_data()
    data[field] = value

    with pytest.raises(ValidationError) as error:
        UserRequest.model_validate(data)

    assert any(
        detail["loc"] == (field,) and detail["type"] == error_type
        for detail in error.value.errors()
    )


@pytest.mark.parametrize(
    ("field", "value"),
    [
        ("document_type", "passport"),
        ("document", "87654321"),
    ],
)
def test_user_update_rejects_document_changes(field, value):
    data = {
        "names": "Roberto",
        "surnames": "Mosquera",
        "phone": "999999999",
        field: value,
    }

    with pytest.raises(ValidationError) as error:
        UserUpdate.model_validate(data)

    assert error.value.errors()[0]["loc"] == (field,)
    assert error.value.errors()[0]["type"] == "extra_forbidden"