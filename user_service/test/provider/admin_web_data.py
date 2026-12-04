from uuid import uuid4
from users.models import UserEntity, UserStatus, DocumentType


def user_data(index=1):
    return UserEntity(id=uuid4(), names=f'Persona {index}', surnames='Prueba',
                      document_type=DocumentType.DNI, document=f'{index:08d}', email=f'person-{uuid4()}@example.com',
                      phone='999999999', mac_address=str(uuid4()), embedding=[0.0]*128,
                      password_hash='test-only', status=UserStatus.ACTIVE)
