import json
from datetime import datetime, timezone
from uuid import uuid4

import pytest
from security.tokens import create_access_token, verify_access_token


def headers(kind, permissions):
    return {"Authorization": "Bearer " + create_access_token(uuid4(), kind, "Prueba", permissions)}


def session(redis, token):
    p = verify_access_token(token)
    key = f"session-{p.jti}"
    redis.values[key] = json.dumps({"user_id": p.sub, "full_name": p.names, "jti": p.jti,
                                    "expires_at": datetime.fromtimestamp(p.exp, timezone.utc).isoformat(),
                                    "is_revoked": False})
    redis.ttls[key] = 300
    return p.jti


def test_admin_list_and_revoke(auth_client, fake_redis):
    admin = headers("admin", ["users.status.manage"])
    assert auth_client.get('/auth/sessions/users', headers=admin).json() == []
    user1 = create_access_token(uuid4(), "user", "Uno", ["users.read"])
    user2 = create_access_token(uuid4(), "user", "Dos", ["users.read"])
    jti1, jti2 = session(fake_redis, user1), session(fake_redis, user2)
    admin_token = create_access_token(uuid4(), "admin", "Admin", [])
    admin_jti = session(fake_redis, admin_token)
    admin_key = f"session-{admin_jti}"
    admin_session = json.loads(fake_redis.values[admin_key])
    admin_session["principal_type"] = "admin"
    fake_redis.values[admin_key] = json.dumps(admin_session)
    response = auth_client.get('/auth/sessions/users', headers=admin)
    assert response.status_code == 200
    assert {x['jti'] for x in response.json()} == {jti1, jti2}
    assert {'user_id', 'full_name', 'jti', 'expires_at'} <= response.json()[0].keys()
    assert auth_client.delete(f'/auth/sessions/users/{admin_jti}', headers=admin).status_code == 404
    assert auth_client.delete(f'/auth/sessions/users/{jti1}', headers=admin).status_code == 204
    assert fake_redis.ttls[f'session-{jti1}'] == 300
    assert [x['jti'] for x in auth_client.get('/auth/sessions/users', headers=admin).json()] == [jti2]
    assert auth_client.get('/users/me', headers={'Authorization': f'Bearer {user1}'}).status_code == 401
    assert auth_client.get('/auth/sessions/users', headers={'Authorization': f'Bearer {user2}'}).status_code == 403
    assert auth_client.delete(f'/auth/sessions/users/{uuid4()}', headers=admin).status_code == 404


@pytest.mark.parametrize('method,path', [('get', '/auth/sessions/users'), ('delete', f'/auth/sessions/users/{uuid4()}')])
def test_access(auth_client, method, path):
    call = getattr(auth_client, method)
    assert call(path).status_code == 401
    assert call(path, headers=headers('user', ['users.status.manage'])).status_code == 403
    assert call(path, headers=headers('admin', [])).status_code == 403
