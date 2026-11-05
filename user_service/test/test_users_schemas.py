import pytest
from pydantic import ValidationError

from users.schemas import UserRequest,UserUpdate

def valid_user_data():
    return {
        "names": "Roberto",
        "surnames": "Mosquera",
        "email": "roberto@example.com",
        "phone": "999999999",
        "mac_address": "device_01",
        "password": "ClaveDePrueba123!",
    }

def test_user_request_accepts_valid_data():
    data = valid_user_data()

    user = UserRequest.model_validate(data)

    assert user.names == "Roberto"
    assert user.email == "roberto@example.com"
    assert user.password == "ClaveDePrueba123!"

def test_user_request_strips_name_spaces():
    data = valid_user_data()
    data["names"] = "  Roberto  "
    data["surnames"] = "  Mosquera  "

    user = UserRequest.model_validate(data)

    assert user.names == "Roberto"
    assert user.surnames == "Mosquera"

def test_user_request_rejects_blank_name():
    data = valid_user_data()
    data["names"] = "   "

    with pytest.raises(ValidationError) as error:
        UserRequest.model_validate(data)

    details = error.value.errors()

    assert details[0]["loc"] == ("names",)
    assert details[0]["type"] == "string_too_short"

def test_user_request_rejects_short_password():
    data = valid_user_data()
    data["password"] = "1234"

    with pytest.raises(ValidationError) as error:
        UserRequest.model_validate(data)

    details = error.value.errors()

    assert details[0]["loc"] == ("password",)
    assert details[0]["type"] == "string_too_short"

def test_user_request_rejects_invalid_email():
    data = valid_user_data()
    data["email"] = "esto-no-es-un-correo"

    with pytest.raises(ValidationError) as error:
        UserRequest.model_validate(data)

    assert error.value.errors()[0]["loc"] == ("email",)

def test_user_update_rejects_email():
    data = {
        "names": "Roberto",
        "surnames": "Mosquera",
        "phone": "999999999",
        "email": "otro@example.com",
    }

    with pytest.raises(ValidationError) as error:
        UserUpdate.model_validate(data)

    details = error.value.errors()

    assert details[0]["loc"] == ("email",)
    assert details[0]["type"] == "extra_forbidden"

def test_dict_to_request_user():
    user_dict = {
        "names": "Roberto Alonso",
        "surnames": "Mosquera Perales",
        "email": "roberto@example.com",
        "phone": "999999999",
        "password": "ClaveDePrueba123!",
        "mac_address": "device_01",
    }
    user = UserRequest.model_validate(user_dict)
    assert user.names == user_dict["names"]
    assert user.surnames == user_dict["surnames"]
    assert user.email == user_dict["email"]
    assert user.phone == user_dict["phone"]
    assert user.password == user_dict["password"]
    assert user.mac_address == user_dict["mac_address"]

def test_error_on_email():
    user_dict = {
        "names": "Roberto Alonso",
        "surnames": "Mosquera Perales",
        "email": "robertoexample.com",
        "phone": "999999999",
        "password": "ClaveDePrueba123!",
        "mac_address": "device_01",
    }
    with pytest.raises(ValidationError):
        UserRequest.model_validate(user_dict)