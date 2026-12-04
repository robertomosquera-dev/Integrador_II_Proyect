"""Shared API/relay configuration: environment > .env.local (or .env) > dev defaults."""
import os
from pathlib import Path
from dotenv import load_dotenv

PROJECT_DIR = Path(__file__).resolve().parent
DEVELOPMENT_DEFAULTS = {
    'DB_USER': 'root',
    'DB_PASSWORD': '1134',
    'DB_HOST': 'localhost',
    'DB_PORT': '5432',
    'DB_NAME': 'users_bank',
    'REDIS_HOST': 'localhost',
    'REDIS_PORT': '6379',
    'KAFKA_BOOTSTRAP_SERVERS': 'localhost:9092',
    'ACCOUNT_BASE_URL': 'http://localhost:8082',
    'ACCOUNT_INTERNAL_TOKEN': 'iUiJJj7RQUmaRtNh_lN6gx9dwr52Z84gBqhVYQua39U',
    'NOTIFICATION_INTERNAL_TOKEN': 'ldX2hJ1_xxhdl_-ju6FeU1hvW8ZQymSuhSFv2ISq1UY',
    'USER_SERVICE_ROOT_PATH': '/api/user',
    'ISSUER': 'user-service',
    'AUDIENCE': 'user-api',
    'ACCESS_TOKEN_MINUTES': '15',
}


def load_environment(directory=PROJECT_DIR):
    local = directory / '.env.local'
    load_dotenv(local if local.exists() else directory / '.env', override=False)
    if os.getenv('APP_ENV', 'development').lower() == 'development':
        for name, value in DEVELOPMENT_DEFAULTS.items():
            os.environ.setdefault(name, value)


def get_setting(name, default=None):
    return os.environ.get(name, default)


def require_setting(name):
    value = get_setting(name)
    if value is None:
        raise RuntimeError('Missing configuration: ' + name)
    return value


load_environment()


def device_change_expose_code() -> bool:
    enabled = get_setting('DEVICE_CHANGE_EXPOSE_CODE', 'false').lower() == 'true'
    if enabled and get_setting('APP_ENV', '').lower() != 'development':
        raise ValueError('La exposición del código solo está permitida en desarrollo')
    return enabled
