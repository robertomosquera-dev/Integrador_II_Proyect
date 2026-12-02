from security.passwords import hash_password, verify_password


def test_hash_password_can_be_verified():
    password = "ClaveDePrueba123!"

    password_hash = hash_password(password)

    assert password_hash != password
    assert verify_password(password, password_hash)


def test_verify_password_rejects_incorrect_password():
    password_hash = hash_password("ClaveDePrueba123!")

    assert not verify_password("OtraClave123!", password_hash)


def test_hash_password_uses_distinct_salts():
    password = "ClaveDePrueba123!"

    first_hash = hash_password(password)
    second_hash = hash_password(password)

    assert first_hash != second_hash
    assert verify_password(password, first_hash)
    assert verify_password(password, second_hash)
