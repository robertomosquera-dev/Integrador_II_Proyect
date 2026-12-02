from uuid import UUID

import pytest
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from admins.models import AdminEntity


def valid_admin_data():
    return AdminEntity(
        names="Roberto Alonso",
        surnames="Mosquera Perales",
        email="roberto@example.com",
        password_hash="hash-ficticio-para-prueba",
    )


def test_save_admin(db_session: Session):
    admin = valid_admin_data()

    db_session.add(admin)
    db_session.flush()

    statement = select(
        AdminEntity.names,
        AdminEntity.surnames,
        AdminEntity.email,
        AdminEntity.password_hash,
        AdminEntity.created_at,
        AdminEntity.updated_at,
    ).where(AdminEntity.id == admin.id)

    result = db_session.execute(statement).one()

    assert isinstance(admin.id, UUID)
    assert result.names == admin.names
    assert result.surnames == admin.surnames
    assert result.email == admin.email
    assert result.password_hash == admin.password_hash
    assert result.created_at is not None
    assert result.updated_at is not None


def test_duplicate_admin_email(db_session: Session):
    one = valid_admin_data()

    db_session.add(one)
    db_session.flush()

    two = valid_admin_data()
    two.names = "Alejandra"
    # Conservamos el mismo correo.

    db_session.add(two)

    with pytest.raises(IntegrityError) as err:
        db_session.flush()

    assert err.value.orig.sqlstate == "23505"


def test_admin_name_is_required(db_session: Session):
    admin = valid_admin_data()
    admin.names = None

    db_session.add(admin)

    with pytest.raises(IntegrityError) as err:
        db_session.flush()

    assert err.value.orig.sqlstate == "23502"


def test_update_admin(db_session: Session):
    admin = valid_admin_data()

    db_session.add(admin)
    db_session.flush()

    admin.names = "Roberto"
    admin.surnames = "Mosquera"

    db_session.flush()

    statement = select(
        AdminEntity.names,
        AdminEntity.surnames,
    ).where(AdminEntity.id == admin.id)

    result = db_session.execute(statement).one()

    assert result.names == "Roberto"
    assert result.surnames == "Mosquera"


def test_delete_admin(db_session: Session):
    admin = valid_admin_data()

    db_session.add(admin)
    db_session.flush()

    admin_id = admin.id

    db_session.delete(admin)
    db_session.flush()

    statement = select(
        AdminEntity.id,
    ).where(AdminEntity.id == admin_id)

    results = db_session.execute(statement).all()

    assert results == []