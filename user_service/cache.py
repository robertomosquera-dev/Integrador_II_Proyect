import json

from redis.asyncio import Redis
from fastapi import FastAPI,Request
from contextlib import asynccontextmanager

@asynccontextmanager
async def lifespan(app: FastAPI):
    redis = Redis(
        host="localhost",
        port=6379,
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
