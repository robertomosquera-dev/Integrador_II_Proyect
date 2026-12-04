import os
from dotenv import load_dotenv
from pathlib import Path
from sqlalchemy.orm import DeclarativeBase,sessionmaker
from sqlalchemy import create_engine,URL

#Es la clase padre base de todas nuestras entidades
class Base(DeclarativeBase):
    pass

env_path = Path(__file__).parent / ".env"
env_local_path = Path(__file__).parent / ".env.local"

if env_local_path.exists():
    load_dotenv(env_local_path)
else:
    load_dotenv(env_path)

database_url = URL.create(
    username=os.environ["DB_USER"],
    password=os.environ["DB_PASSWORD"],
    host=os.environ["DB_HOST"],
    port=int(os.environ["DB_PORT"]),
    database=os.environ["DB_NAME"],
    drivername="postgresql+psycopg"
)

engine = create_engine(database_url,pool_pre_ping=True,hide_parameters=True)

SessionLocal = sessionmaker(bind=engine)