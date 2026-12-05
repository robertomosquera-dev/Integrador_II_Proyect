import pytest
import cv2
import numpy as np
import os
import cache
import json
from pathlib import Path
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.orm import Session
from uuid import uuid7
from database import engine,Base
from admins.models import AdminEntity
from users.models import UserEntity
from permissions.models import PermissionEntity

from users.service import UserService
from users.dependencies import get_user_service
from users.repository import UserRepository, CodeRepository
from admins.service import AdminService
from admins.repository import AdminRepository
from permissions.service import PermissionService
from permissions.repository import PermissionRepository
from auth.service import AuthService
from auth.dependencies import get_auth_service
from main import app
from users.schemas import UserRequest

@pytest.fixture(scope="session")
def test_engine():
    url_test = engine.url.set(database='user_service_test')
    if engine.url.database == url_test.database:
        raise RuntimeError("La base de datos de pruebas debe ser distinta a la de desarrollo")

    testing_engine = create_engine(
        url_test,
        pool_pre_ping=True
    )
    try:
        # El esquema de pruebas debe estar preparado externamente.
        with testing_engine.connect() as connection:
            connection.execute(text("SELECT 1"))
        yield testing_engine
    finally:
        testing_engine.dispose()


@pytest.fixture
def db_session(test_engine):
    with test_engine.connect() as connection:
        transaction = connection.begin()
        with Session(bind=connection, join_transaction_mode="create_savepoint") as session:
            try:
                yield session
            finally:
                session.rollback()
        transaction.rollback()

@pytest.fixture
def user_repository(db_session: Session) -> UserRepository:
    return UserRepository(db_session)


@pytest.fixture
def permission_repository(db_session: Session) -> PermissionRepository:
    return PermissionRepository(db_session)


@pytest.fixture
def permission_service(permission_repository: PermissionRepository) -> PermissionService:
    return PermissionService(permission_repository)


@pytest.fixture
def user_service(
    user_repository: UserRepository,
    permission_service: PermissionService,
) -> UserService:
    return UserService(user_repository, permission_service, CodeRepository(user_repository.session))


@pytest.fixture
def activation_code(db_session):
    """Use the real code created during registration, without bypassing activation."""
    from sqlalchemy import select
    from users.models import UserCodeVerificationEntity

    def find(user_id):
        return db_session.scalars(select(UserCodeVerificationEntity).where(
            UserCodeVerificationEntity.user_id == user_id
        )).one().code
    return find


@pytest.fixture
def auth_service(
    user_repository: UserRepository,
    admin_repository: AdminRepository,
    admin_service: AdminService,
    permission_repository: PermissionRepository,
    user_service: UserService,
) -> AuthService:
    return AuthService(user_repository, admin_repository, admin_service, permission_repository, user_service)


@pytest.fixture
def fake_redis(monkeypatch: pytest.MonkeyPatch):
    class FakeRedis:
        def __init__(self):
            self.values: dict[str, str] = {}
            self.ttls: dict[str, int] = {}

        async def ping(self):
            return True

        async def set(self, key: str, value: str, ex: int | None = None, keepttl: bool = False):
            self.values[key] = value
            if not keepttl:
                self.ttls[key] = ex

        async def get(self, key: str):
            return self.values.get(key)

        async def incr(self, key: str):
            value = int(self.values.get(key, 0)) + 1
            self.values[key] = str(value)
            return value

        async def expire(self, key: str, seconds: int):
            self.ttls[key] = seconds
            return True

        async def delete(self, key: str):
            existed = key in self.values
            self.values.pop(key, None)
            self.ttls.pop(key, None)
            return int(existed)

        async def scan_iter(self, match: str):
            for key in list(self.values):
                if key.startswith("session-"):
                    yield key

        async def eval(self, script: str, count: int, key: str, jti=None):
            value = self.values.get(key)
            if not value:
                return 0
            session = json.loads(value)
            if not all(k in session for k in ("user_id", "full_name", "expires_at")) or session.get("jti") != jti or session.get("is_revoked") is True or session.get("principal_type", "user") != "user":
                return 0
            session["is_revoked"] = True
            self.values[key] = json.dumps(session)
            return 1

        async def aclose(self):
            pass

    redis = FakeRedis()
    monkeypatch.setattr(cache, "Redis", lambda **_kwargs: redis)
    return redis


@pytest.fixture
def auth_client(auth_service: AuthService, fake_redis):
    app.dependency_overrides[get_auth_service] = lambda: auth_service
    app.dependency_overrides[get_user_service] = lambda: auth_service.user_service
    try:
        with TestClient(app) as client:
            yield client
    finally:
        app.dependency_overrides.clear()


@pytest.fixture
def registration_request() -> UserRequest:
    unique_id = uuid7()
    return UserRequest(
        names="Usuario",
        surnames="De Prueba",
        email=f"registro-{unique_id}@example.com",
        password="ClaveDePrueba123!",
        phone="999999999",
        mac_address=f"device-{unique_id}",
        document=str(unique_id.int)[:10],
    )


@pytest.fixture
def registration_image() -> bytes:
    image = np.zeros((320, 320, 3), dtype=np.uint8)
    encoded, buffer = cv2.imencode(".png", image)
    assert encoded
    return buffer.tobytes()


@pytest.fixture(scope="session")
def registration_photo() -> bytes:
    path = Path(os.getenv("ACCOUNT_E2E_FACE", Path(__file__).parent / "face.jpg"))
    if not path.is_file():
        pytest.skip("Añade una foto con un rostro en test/face.jpg")
    return path.read_bytes()


@pytest.fixture(scope="session")
def authorized_liveness_video() -> bytes:
    path = Path(os.getenv("ACCOUNT_E2E_LIVE_VIDEO", Path(__file__).parent / "face-live.mp4"))
    if not path.is_file():
        pytest.skip("Configura ACCOUNT_E2E_LIVE_VIDEO con la ruta externa al video autorizado")
    return path.read_bytes()


@pytest.fixture(scope="session")
def different_person_photo() -> bytes:
    path = Path(os.getenv("ACCOUNT_E2E_FACE_OTHER", Path(__file__).parent / "face_2.png"))
    if not path.is_file():
        pytest.skip("Añade una foto de otra persona en test/face_2.png")
    return path.read_bytes()


@pytest.fixture(scope="session")
def same_person_photo() -> bytes:
    path = Path(os.getenv("ACCOUNT_E2E_FACE_THIRD", Path(__file__).parent / "face_3.jpg"))
    if not path.is_file():
        pytest.skip("Añade otra foto del usuario en test/face_3.jpg")
    return path.read_bytes()


@pytest.fixture(scope="session")
def third_person_photo() -> bytes:
    path = Path(os.getenv("ACCOUNT_E2E_FACE_THIRD_PERSON", Path(__file__).parent / "face_4.jpeg"))
    if not path.is_file():
        pytest.skip("Configura ACCOUNT_E2E_FACE_THIRD_PERSON con una tercera identidad facial de prueba")
    return path.read_bytes()


@pytest.fixture
def admin_repository(db_session: Session) -> AdminRepository:
    return AdminRepository(db_session)


@pytest.fixture
def admin_service(
    admin_repository: AdminRepository,
    permission_service: PermissionService,
) -> AdminService:
    return AdminService(admin_repository, permission_service)


@pytest.fixture
def accepted_liveness(monkeypatch):
    """Solo para regresiones que no ejercitan el vínculo de foto y video."""
    from unittest.mock import Mock
    gate = Mock()
    monkeypatch.setattr('auth.service.require_liveness', gate)
    monkeypatch.setattr('biometrics.identity.capture_matches', Mock(return_value=True))
    return gate


@pytest.fixture
def liveness_video(tmp_path):
    """Video sintético para probar decodificación, no precisión PAD."""
    path = tmp_path / 'input.mp4'
    writer = cv2.VideoWriter(str(path), cv2.VideoWriter_fourcc(*'mp4v'), 10, (64, 64))
    try:
        for level in range(0, 100, 5):
            writer.write(np.full((64, 64, 3), level, np.uint8))
    finally:
        writer.release()
    video = path.read_bytes()
    path.unlink()
    return video


@pytest.fixture
def device_change(db_session, user_service, registration_request):
    from auth.models import DeviceChangeRequest
    from auth.device_change import DeviceChangeService
    from users.models import UserStatus
    DeviceChangeRequest.__table__.create(db_session.connection(), checkfirst=True)
    saved = user_service.save_user(registration_request, [0.] * 128)
    user = user_service.repository.find_by_id(saved.id)
    user.status = UserStatus.ACTIVE
    db_session.flush()
    return DeviceChangeService(db_session), user


@pytest.fixture(scope="session")
def integration_test_keys():
    from cryptography.hazmat.primitives.asymmetric import rsa
    from cryptography.hazmat.primitives import serialization
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    return (key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                             serialization.NoEncryption()).decode(),
            key.public_key().public_bytes(serialization.Encoding.PEM,
                                         serialization.PublicFormat.SubjectPublicKeyInfo).decode())


@pytest.fixture(autouse=True)
def use_exclusive_test_keys(monkeypatch, integration_test_keys):
    private, public = integration_test_keys
    monkeypatch.setattr('security.tokens.load_private_key', lambda: private)
    monkeypatch.setattr('security.tokens.load_public_key', lambda: public)
    monkeypatch.setattr('auth.router.load_public_key', lambda: public)


@pytest.fixture
def account_http(monkeypatch):
    calls = []
    class Socket:
        def settimeout(self, value): pass
    class Response:
        status = 200
        def read(self, limit):
            return json.dumps({'id': calls[-1][0], 'userId': calls[-1][0]}).encode()
    class Connection:
        def __init__(self, *args, **kwargs): self.sock=Socket()
        def request(self, method, path, body, headers):
            calls.append((path.rsplit('/',1)[-1], json.loads(body)))
            if hook[0]: hook[0](calls[-1])
        def getresponse(self): return Response()
        def close(self): pass
    hook = [None]
    monkeypatch.setenv('ACCOUNT_BASE_URL','http://account.test:8082')
    monkeypatch.setenv('ACCOUNT_INTERNAL_TOKEN','test-only-internal')
    monkeypatch.setattr('auth.account_client.HTTPConnection',Connection)
    return calls, hook
