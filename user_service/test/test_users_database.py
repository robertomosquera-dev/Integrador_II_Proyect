from datetime import datetime
from uuid import UUID, uuid7
import pytest
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session
from sqlalchemy import select
from users.models import UserEntity, DocumentType, UserStatus


def valid_user_data():
    return UserEntity(
        names='Roberto Alonso',
        surnames='Mosquera Perales',
        email='alonsogtp50@gmail.com',
        document='77533368',
        password_hash='contrasena123',
        phone='984273123',
        mac_address='driver_01_lima_#302',
        embedding=[0.0] * 128,
    )


def test_save_user(db_session: Session):
    user = valid_user_data()

    db_session.add(user)

    db_session.flush()

    statement = select(
        UserEntity.names,
        UserEntity.surnames,
        UserEntity.email,
        UserEntity.created_at,
        UserEntity.updated_at,
        UserEntity.document_type,
    ).where(UserEntity.document == '77533368' , UserEntity.id == user.id)

    result = db_session.execute(statement).one()

    assert isinstance(user.id, UUID)
    assert result.names == user.names
    assert result.surnames == user.surnames
    assert result.email == user.email
    assert result.document_type == user.document_type
    assert result.created_at is not None
    assert result.updated_at is not None

def test_insert_id(db_session: Session):
    user = valid_user_data()
    user.id = uuid7()
    db_session.add(user)
    db_session.flush()
    statement = select(
        UserEntity.names,
        UserEntity.document,
    ).where(UserEntity.id == user.id)
    result = db_session.execute(statement).one()
    print("ID generado manualmente: ", user.id)
    print("ID traido desde la bd: ", user.id)
    assert isinstance(user.id, UUID)
    assert result.names == user.names
    assert result.document == user.document

def test_insert_datetime(db_session: Session):
    user = valid_user_data()
    date_now = datetime.now()
    user.updated_at = date_now
    user.created_at = date_now
    db_session.add(user)
    db_session.flush()
    statement = select(
        UserEntity.created_at,
        UserEntity.updated_at,
    ).where(UserEntity.id == user.id)
    result = db_session.execute(statement).one()
    assert isinstance(user.updated_at, datetime)
    assert result.created_at is not None
    assert result.updated_at is not None
    assert result.created_at == result.updated_at

def test_user_status_default(db_session: Session):
    user = valid_user_data()
    db_session.add(user)
    db_session.flush()
    statement = select(UserEntity.status).where(UserEntity.id == user.id)
    result = db_session.execute(statement).one()
    assert isinstance(result.status, UserStatus)
    assert result.status == UserStatus.INACTIVE

def test_user_document_type_default(db_session: Session):
    user = valid_user_data()
    db_session.add(user)
    db_session.flush()
    statement = select(UserEntity.document_type).where(UserEntity.id == user.id)
    result = db_session.execute(statement).one()
    assert isinstance(result.document_type, DocumentType)
    assert result.document_type == DocumentType.DNI

def test_duplicate_email(db_session: Session):
    one = valid_user_data()
    db_session.add(one)
    db_session.flush()
    two = UserEntity(
        names="Alejandra Maria",
        surnames="Gomez Perales",
        email=one.email,
        document="42375432",
        password_hash="hash-de-prueba",
        phone="999999999",
        mac_address="driver_02",
        embedding=[0.0] * 128,
    )
    db_session.add(two)
    with pytest.raises(IntegrityError) as err:
        db_session.flush()
    assert err.value.orig.sqlstate == "23505"

def test_duplicate_document(db_session: Session):
    one = valid_user_data()
    db_session.add(one)
    db_session.flush()

    two = valid_user_data()
    two.email = "otro@example.com"
    two.mac_address = "driver_02"
    # Conservamos el mismo documento.

    db_session.add(two)

    with pytest.raises(IntegrityError) as err:
        db_session.flush()

    assert err.value.orig.sqlstate == "23505"


def test_duplicate_mac_address(db_session: Session):
    one = valid_user_data()
    db_session.add(one)
    db_session.flush()

    two = valid_user_data()
    two.email = "otro@example.com"
    two.document = "42375432"
    # Conservamos la misma MAC.

    db_session.add(two)

    with pytest.raises(IntegrityError) as err:
        db_session.flush()

    assert err.value.orig.sqlstate == "23505"


def test_name_is_required(db_session: Session):
    user = valid_user_data()
    user.names = None

    db_session.add(user)

    with pytest.raises(IntegrityError) as err:
        db_session.flush()

    # Violación de una restricción NOT NULL.
    assert err.value.orig.sqlstate == "23502"


def test_update_user(db_session: Session):
    user = valid_user_data()
    db_session.add(user)
    db_session.flush()

    user.names = "Roberto"
    user.phone = "999999999"

    db_session.flush()

    statement = select(
        UserEntity.names,
        UserEntity.phone,
    ).where(UserEntity.id == user.id)

    result = db_session.execute(statement).one()

    assert result.names == "Roberto"
    assert result.phone == "999999999"


def test_delete_user(db_session: Session):
    user = valid_user_data()
    db_session.add(user)
    db_session.flush()

    user_id = user.id

    db_session.delete(user)
    db_session.flush()

    statement = select(
        UserEntity.id,
    ).where(UserEntity.id == user_id)

    results = db_session.execute(statement).all()

    assert results == []
