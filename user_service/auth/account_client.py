"""One bounded HTTP attempt; no credentials or response bodies are logged."""
from config import get_setting
import json
from math import isfinite
from http.client import HTTPConnection, HTTPSConnection, HTTPException
from urllib.parse import urlsplit
from uuid import UUID
from typing import Literal


def provision_account(user_id: UUID, owner_full_name: str, email: str) -> Literal['READY', 'PENDING']:
    connection = None
    try:
        base = urlsplit(get_setting('ACCOUNT_BASE_URL', ''))
        secret = get_setting('ACCOUNT_INTERNAL_TOKEN', '')
        if base.scheme not in {'http', 'https'} or not base.hostname or not secret:
            return 'PENDING'
        connect_timeout = float(get_setting('ACCOUNT_CONNECT_TIMEOUT_SECONDS', '2'))
        read_timeout = float(get_setting('ACCOUNT_READ_TIMEOUT_SECONDS', '5'))
        if not all(isfinite(value) and value > 0 for value in (connect_timeout, read_timeout)):
            return 'PENDING'
        connection_type = HTTPSConnection if base.scheme == 'https' else HTTPConnection
        connection = connection_type(base.hostname, base.port, timeout=connect_timeout)
        connection.request('PUT', f'{base.path.rstrip("/")}/internal/accounts/{user_id}',
                           json.dumps({'ownerFullName': owner_full_name, 'email': email}),
                           {'Content-Type': 'application/json', 'X-Internal-Token': secret})
        connection.sock.settimeout(read_timeout)
        response = connection.getresponse()
        if response.status != 200:
            return 'PENDING'
        payload = json.loads(response.read(65536))
        if not isinstance(payload, dict) or not isinstance(payload.get('id'), str):
            return 'PENDING'
        UUID(payload['id'])
        return 'READY' if payload['userId'] == str(user_id) else 'PENDING'
    except (OSError, HTTPException, ValueError, TypeError, KeyError):
        return 'PENDING'
    finally:
        if connection is not None:
            connection.close()
