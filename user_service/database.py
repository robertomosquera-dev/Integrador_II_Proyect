from config import require_setting
from sqlalchemy.orm import DeclarativeBase,sessionmaker
from sqlalchemy import create_engine,URL

#Es la clase padre base de todas nuestras entidades
class Base(DeclarativeBase):
    pass

database_url = URL.create(
    username=require_setting("DB_USER"),
    password=require_setting("DB_PASSWORD"),
    host=require_setting("DB_HOST"),
    port=int(require_setting("DB_PORT")),
    database=require_setting("DB_NAME"),
    drivername="postgresql+psycopg"
)

engine = create_engine(database_url,pool_pre_ping=True,hide_parameters=True)

SessionLocal = sessionmaker(bind=engine)
