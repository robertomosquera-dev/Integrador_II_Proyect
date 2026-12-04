from uuid import UUID
from sqlalchemy import delete, select, func, or_
from sqlalchemy.orm import Session
from users.models import CodeType, UserEntity, UserCodeVerificationEntity


class UserRepository:
    def __init__(self,session: Session):
        self.session = session

    def save(self, user: UserEntity) -> UserEntity:
        self.session.add(user)
        self.session.flush()
        return user

    def find_by_id(self, user_id: UUID) -> UserEntity | None:
        return self.session.get(UserEntity, user_id)

    def find_by_email(self, email: str) -> UserEntity | None:
        statement = select(UserEntity).where(UserEntity.email == email)
        return self.session.execute(statement).scalars().one_or_none()

    def find_by_document(self, document: str) -> UserEntity | None:
        statement = select(UserEntity).where(UserEntity.document == document)
        return self.session.execute(statement).scalars().one_or_none()

    def find_by_mac(self, mac:str) -> UserEntity | None:
        statement = select(UserEntity).where(UserEntity.mac_address == mac)
        return self.session.execute(statement).scalars().one_or_none()

    def find_page(self, page: int, size: int, query: str):
        filters = []
        if query:
            escaped = query.replace('!', '!!').replace('%', '!%').replace('_', '!_')
            pattern = '%' + escaped + '%'
            filters.append(or_(
                func.concat(UserEntity.names, ' ', UserEntity.surnames).ilike(pattern, escape='!'),
                UserEntity.document.ilike(pattern, escape='!'),
                UserEntity.email.ilike(pattern, escape='!')))
        total = self.session.scalar(select(func.count()).select_from(UserEntity).where(*filters))
        rows = self.session.scalars(select(UserEntity).where(*filters)
            .order_by(UserEntity.created_at.desc(), UserEntity.id.asc())
            .offset(page * size).limit(size)).all()
        return rows, total


class CodeRepository:
    def __init__(self,session: Session):
        self.session = session

    def save(self, code: UserCodeVerificationEntity) -> UserCodeVerificationEntity:
        self.session.add(code)
        self.session.flush()
        return code

    def delete_activation_codes(self, user_id: UUID) -> None:
        self.session.execute(delete(UserCodeVerificationEntity).where(
            UserCodeVerificationEntity.user_id == user_id,
            UserCodeVerificationEntity.type == CodeType.VERIFIED,
        ))

    def find_by_code(
            self,
            user_id: UUID,
            code:str
    ) -> UserCodeVerificationEntity | None:
        statement = (
            select(UserCodeVerificationEntity)
            .where(
                UserCodeVerificationEntity.code == code,
                UserCodeVerificationEntity.user_id == user_id
            )
        )
        return self.session.execute(statement).scalars().one_or_none()
