from typing import Annotated

from fastapi import Depends
from sqlalchemy.orm import Session

from database import SessionLocal


def get_db_session():
    with SessionLocal.begin() as session:
        yield session


DbSessionDep = Annotated[
    Session,
    Depends(get_db_session, scope="function"),
]