import pytest
from sqlalchemy import create_engine
from sqlalchemy.orm import Session
from database import engine,Base
from admins.models import AdminEntity
from users.models import UserEntity
from permissions.models import PermissionEntity

from users.service import UserService
from users.repository import UserRepository
from admins.service import AdminService
from admins.repository import AdminRepository
from permissions.service import PermissionService
from permissions.repository import PermissionRepository
from auth.service import AuthService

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
        Base.metadata.create_all(testing_engine)
        yield testing_engine
    finally:
        testing_engine.dispose()


@pytest.fixture
def db_session(test_engine):
    with Session(bind=test_engine) as session:
        try:
            yield session
        finally:
            session.rollback()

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
    return UserService(user_repository, permission_service)


@pytest.fixture
def auth_service(
    user_repository: UserRepository,
    admin_repository: AdminRepository,
    admin_service: AdminService,
    permission_repository: PermissionRepository,
) -> AuthService:
    return AuthService(user_repository, admin_repository, admin_service, permission_repository)


@pytest.fixture
def admin_repository(db_session: Session) -> AdminRepository:
    return AdminRepository(db_session)


@pytest.fixture
def admin_service(
    admin_repository: AdminRepository,
    permission_service: PermissionService,
) -> AdminService:
    return AdminService(admin_repository, permission_service)
