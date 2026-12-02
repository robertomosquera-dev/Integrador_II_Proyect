import pytest
import cache
import asyncio
from unittest.mock import AsyncMock


@pytest.mark.usefixtures("accepted_liveness")
def test_shared_lockout_and_success_reset(auth_client, fake_redis, user_service, registration_request, monkeypatch, activation_code):
    monkeypatch.setattr(cache, "LOGIN_LOCK_SECONDS", 30)
    user = user_service.save_user(registration_request, [0.0] * 128)
    user_service.activate_user(user.id, activation_code(user.id))
    key = f"login-attempts:{user.id}"
    credentials = {"document": user.document, "password": "incorrecta", "mac_id": user.mac_address}
    face = {"face": ("face.jpg", b"invalid", "image/jpeg"), "face_video": ("video.mp4", b"x", "video/mp4")}
    assert auth_client.post('/auth/login/credentials/user', json=credentials).status_code == 401
    assert int(fake_redis.values[key]) == 1
    assert auth_client.post('/auth/login/face', data={"mac_id": user.mac_address}, files=face).status_code == 401
    assert int(fake_redis.values[key]) == 2
    assert auth_client.post('/auth/login/credentials/user', json=credentials).status_code == 401
    assert fake_redis.ttls[key] == 30
    credentials['password'] = registration_request.password
    assert auth_client.post('/auth/login/credentials/user', json=credentials).status_code == 429
    fake_redis.values.pop(key)
    fake_redis.ttls.pop(key)
    credentials['password'] = 'incorrecta'
    assert auth_client.post('/auth/login/credentials/user', json=credentials).status_code == 401
    credentials['password'] = registration_request.password
    assert auth_client.post('/auth/login/credentials/user', json=credentials).status_code == 200
    assert key not in fake_redis.values


@pytest.mark.usefixtures("accepted_liveness")
def test_default_lock_duration():
    assert cache.LOGIN_LOCK_SECONDS == 180


@pytest.mark.usefixtures("accepted_liveness")
def test_active_lock_is_not_extended_or_deleted(monkeypatch):
    monkeypatch.setattr(cache, "LOGIN_LOCK_SECONDS", 30)
    redis = AsyncMock()
    redis.get.return_value = "3"
    asyncio.run(cache.login_failed(redis, "usuario"))
    assert asyncio.run(cache.login_succeeded(redis, "usuario")) is False
    redis.incr.assert_not_awaited()
    redis.expire.assert_not_awaited()
    redis.delete.assert_not_awaited()


@pytest.mark.usefixtures("accepted_liveness")
def test_expired_lock_allows_new_attempt():
    redis = AsyncMock()
    redis.get.return_value = None
    redis.incr.return_value = 1
    asyncio.run(cache.login_failed(redis, "usuario"))
    redis.incr.assert_awaited_once_with("login-attempts:usuario")
    redis.expire.assert_not_awaited()
