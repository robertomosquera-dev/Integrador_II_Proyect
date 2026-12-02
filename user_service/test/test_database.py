from database import SessionLocal
from sqlalchemy import text

def test_database_connection():
    with SessionLocal() as session:
        result = session.execute(text("SELECT 1")).scalar_one()
        assert result == 1