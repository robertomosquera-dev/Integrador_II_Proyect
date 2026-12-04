from config import get_setting
import json

from redis.asyncio import Redis
from fastapi import FastAPI,Request
from contextlib import asynccontextmanager

LOGIN_LOCK_SECONDS = int(get_setting("LOGIN_LOCK_SECONDS", "180"))


async def login_locked(redis: Redis, user_id: str) -> bool:
    value = await redis.get(f"login-attempts:{user_id}")
    return value is not None and int(value) >= 3


async def login_failed(redis: Redis, user_id: str) -> None:
    key = f"login-attempts:{user_id}"
    count = int(await redis.get(key) or 0)
    if count >= 3:
        return
    count = await redis.incr(key)
    if count == 3:
        await redis.expire(key, LOGIN_LOCK_SECONDS)


async def login_succeeded(redis: Redis, user_id: str) -> bool:
    key = f"login-attempts:{user_id}"
    count = int(await redis.get(key) or 0)
    if count >= 3:
        return False
    await redis.delete(key)
    return True

@asynccontextmanager
async def lifespan(app: FastAPI):
    redis = Redis(
        host=get_setting("REDIS_HOST", "localhost"),
        port=int(get_setting("REDIS_PORT", "6379")),
        decode_responses=True
    )
    try:
        await redis.ping()
        app.state.redis = redis
        yield
    finally:
        await redis.aclose()

def get_redis(request:Request):
    return request.app.state.redis

async def set_cache(
        redis:Redis,
        key:str,
        value:dict,
        ttl:int=300
):
    await redis.set(
        key,
        json.dumps(value),
        ex=ttl
    )

async def get_cache(
        redis:Redis,
        key:str
):
    value = await redis.get(key)
    return json.loads(value) if value is not None else None


async def list_user_sessions(redis: Redis) -> list[dict]:
    sessions = []

    async for key in redis.scan_iter(match="session-*"):
        session = await get_cache(redis, key)

        if session and not session.get("is_revoked", False):
            sessions.append(session)

    return sessions

async def revoke_user_session(redis: Redis, jti: str) -> bool:
    key = f"session-{jti}"

    session = await get_cache(redis, key)

    if not session or session.get("is_revoked", False):
        return False

    session["is_revoked"] = True

    await redis.set(
        key,
        json.dumps(session),
        keepttl=True
    )

    return True
