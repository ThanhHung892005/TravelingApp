"""Lớp hạ tầng Redis dùng chung (cache JSON, rate-limit, thu hồi JWT, chặn chạy lặp).

Thiết kế fail-open & tương thích ngược:
- Khi có REDIS_URL (Docker / Upstash / Cloud): dùng ConnectionPool + Lua script atomic.
- Khi REDIS_URL trống (chạy tay / pytest) hoặc Redis gặp sự cố: tự fallback an toàn, không làm sập API.
"""
from __future__ import annotations

import hashlib
import json
import logging
import threading
import time
import uuid
from typing import Any

from .config import settings

logger = logging.getLogger(__name__)

KEY_PREFIX = "traveling:v1:"

# Atomic sliding-window rate limit (1 phút + 1 giờ) trên Redis Sorted Set
_SLIDING_WINDOW_LUA = """
local key = KEYS[1]
local now = tonumber(ARGV[1])
local per_min = tonumber(ARGV[2])
local per_hour = tonumber(ARGV[3])
local member = ARGV[4]

redis.call('ZREMRANGEBYSCORE', key, '-inf', now - 3600)
local hour_count = redis.call('ZCARD', key)
if hour_count >= per_hour then
    return 0
end
local min_count = redis.call('ZCOUNT', key, now - 60, '+inf')
if min_count >= per_min then
    return 0
end
redis.call('ZADD', key, now, member)
redis.call('EXPIRE', key, 3600)
return 1
"""

# Atomic fixed-window counter (chống brute-force đăng nhập)
_FIXED_WINDOW_LUA = """
local key = KEYS[1]
local limit = tonumber(ARGV[1])
local window = tonumber(ARGV[2])

local current = redis.call('INCR', key)
if current == 1 then
    redis.call('EXPIRE', key, window)
end
if current > limit then
    return 0
end
return 1
"""

_lock = threading.Lock()
_pool: Any = None
_client: Any = None
_client_url: str = ""
_client_override: Any = None

# Fallback cục bộ khi REDIS_URL trống (dev/pytest)
_local_fixed: dict[str, tuple[int, float]] = {}
_local_revoked: dict[int, tuple[int, float]] = {}
_local_cooldowns: dict[str, float] = {}


def _k(key: str) -> str:
    return f"{KEY_PREFIX}{key}"


def set_client_override(client: Any) -> None:
    """Dùng cho unit test để tiêm fake/mock Redis client."""
    global _client_override
    with _lock:
        _client_override = client


def reset_local_state() -> None:
    """Xoá trạng thái fallback trong RAM (dùng giữa các pytest)."""
    with _lock:
        _local_fixed.clear()
        _local_revoked.clear()
        _local_cooldowns.clear()


def get_redis():
    """Trả về redis.Redis client dùng chung hoặc None nếu chưa cấu hình REDIS_URL."""
    global _pool, _client, _client_url
    if _client_override is not None:
        return _client_override
    url = (settings.redis_url or "").strip()
    if not url:
        return None
    with _lock:
        if _client is not None and _client_url == url:
            return _client
        try:
            import redis

            _pool = redis.ConnectionPool.from_url(
                url,
                max_connections=20,
                socket_connect_timeout=1.5,
                socket_timeout=1.5,
                decode_responses=True,
            )
            _client = redis.Redis(connection_pool=_pool)
            _client_url = url
            return _client
        except Exception as exc:
            logger.warning("Không khởi tạo được Redis client: %s", type(exc).__name__)
            return None


def close_redis() -> None:
    """Đóng connection pool khi tắt server."""
    global _pool, _client, _client_url
    with _lock:
        if _pool is not None:
            try:
                _pool.disconnect()
            except Exception:
                pass
        _pool = None
        _client = None
        _client_url = ""


def redis_status() -> str:
    """Trạng thái cho /health: 'ok' | 'disabled' | 'degraded'."""
    r = get_redis()
    if r is None:
        return "disabled"
    try:
        return "ok" if r.ping() else "degraded"
    except Exception:
        return "degraded"


# ---------------- 1. Cache JSON dùng chung ----------------
def cache_get_json(key: str) -> Any | None:
    r = get_redis()
    if r is None:
        return None
    try:
        raw = r.get(_k(key))
        return json.loads(raw) if raw is not None else None
    except Exception as exc:
        logger.debug("Redis cache_get_json lỗi (%s): %s", key, type(exc).__name__)
        return None


def cache_set_json(key: str, value: Any, ttl_seconds: int) -> bool:
    r = get_redis()
    if r is None:
        return False
    try:
        r.setex(_k(key), ttl_seconds, json.dumps(value, ensure_ascii=False))
        return True
    except Exception as exc:
        logger.debug("Redis cache_set_json lỗi (%s): %s", key, type(exc).__name__)
        return False


def cache_delete(*keys: str) -> None:
    r = get_redis()
    if r is None or not keys:
        return
    try:
        r.delete(*[_k(k) for k in keys])
    except Exception as exc:
        logger.debug("Redis cache_delete lỗi: %s", type(exc).__name__)


# ---------------- 2. Chặn chạy lặp (Daily Guard / Idempotency) ----------------
def run_once_per_window(key: str, ttl_seconds: int) -> bool:
    """Trả True nếu đây là lần đầu trong cửa sổ ttl_seconds (nên thực thi tác vụ).

    Khi không có Redis hoặc Redis lỗi, trả True để đảm bảo nghiệp vụ vẫn chạy đúng.
    """
    r = get_redis()
    if r is None:
        return True
    try:
        return bool(r.set(_k(key), "1", nx=True, ex=ttl_seconds))
    except Exception as exc:
        logger.debug("Redis run_once_per_window lỗi (%s): %s", key, type(exc).__name__)
        return True


# ---------------- 3. Rate Limit phân tán ----------------
def sliding_window_allow(key: str, per_minute: int, per_hour: int, now: float | None = None) -> bool | None:
    """Kiểm tra cửa sổ trượt 1 phút + 1 giờ bằng Lua script atomic.

    Trả True/False nếu Redis xử lý thành công; trả None nếu không có Redis (caller fallback về RAM).
    """
    r = get_redis()
    if r is None:
        return None
    ts = time.time() if now is None else float(now)
    member = f"{ts:.6f}:{uuid.uuid4().hex[:8]}"
    try:
        allowed = r.eval(_SLIDING_WINDOW_LUA, 1, _k(key), str(ts), str(per_minute), str(per_hour), member)
        return bool(int(allowed))
    except Exception as exc:
        logger.warning("Redis sliding_window_allow lỗi (%s): %s", key, type(exc).__name__)
        return None


def fixed_window_allow(key: str, limit: int, window_seconds: int, now: float | None = None) -> bool:
    """Đếm số lần thử trong cửa sổ cố định (dùng cho chống brute-force /auth/login)."""
    r = get_redis()
    if r is not None:
        try:
            allowed = r.eval(_FIXED_WINDOW_LUA, 1, _k(key), str(limit), str(window_seconds))
            return bool(int(allowed))
        except Exception as exc:
            logger.warning("Redis fixed_window_allow lỗi (%s): %s", key, type(exc).__name__)
    # Fallback trong RAM
    t = time.monotonic() if now is None else float(now)
    with _lock:
        count, exp = _local_fixed.get(key, (0, 0.0))
        if t >= exp:
            count, exp = 0, t + window_seconds
        count += 1
        _local_fixed[key] = (count, exp)
        return count <= limit


def fixed_window_reset(key: str) -> None:
    """Xoá bộ đếm (ví dụ sau khi đăng nhập thành công)."""
    r = get_redis()
    if r is not None:
        try:
            r.delete(_k(key))
        except Exception:
            pass
    with _lock:
        _local_fixed.pop(key, None)


# ---------------- 4. Thu hồi JWT (Revocation) ----------------
def set_revoked_before(user_id: int, timestamp: int, ttl_seconds: int) -> None:
    """Đánh dấu mọi JWT của user_id cấp trước `timestamp` đều hết hiệu lực."""
    key = f"auth:revoked_before:{user_id}"
    r = get_redis()
    if r is not None:
        try:
            r.setex(_k(key), ttl_seconds, str(int(timestamp)))
            return
        except Exception as exc:
            logger.warning("Redis set_revoked_before lỗi: %s", type(exc).__name__)
    with _lock:
        _local_revoked[user_id] = (int(timestamp), time.monotonic() + ttl_seconds)


def get_revoked_before(user_id: int) -> int | None:
    """Lấy mốc thời gian thu hồi JWT của user_id (hoặc None nếu chưa bị thu hồi)."""
    key = f"auth:revoked_before:{user_id}"
    r = get_redis()
    if r is not None:
        try:
            val = r.get(_k(key))
            return int(val) if val is not None else None
        except Exception as exc:
            logger.debug("Redis get_revoked_before lỗi: %s", type(exc).__name__)
    with _lock:
        entry = _local_revoked.get(user_id)
        if entry is None:
            return None
        ts, exp = entry
        if time.monotonic() >= exp:
            _local_revoked.pop(user_id, None)
            return None
        return ts


# ---------------- 5. Cooldown cho API Key / Model (không lưu key thật) ----------------
def key_fingerprint(secret: str) -> str:
    """Băm ngắn 12 ký tự để định danh API key trên Redis/log mà không bao giờ lộ key thật."""
    return hashlib.sha256((secret or "").encode("utf-8")).hexdigest()[:12]


def set_cooldown(name: str, ttl_seconds: int) -> None:
    """Đánh dấu một key hoặc cặp (key, model) tạm nghỉ trong ttl_seconds."""
    if ttl_seconds <= 0:
        return
    key = f"ai:cd:{name}"
    r = get_redis()
    if r is not None:
        try:
            r.setex(_k(key), ttl_seconds, "1")
            return
        except Exception as exc:
            logger.debug("Redis set_cooldown lỗi (%s): %s", name, type(exc).__name__)
    with _lock:
        _local_cooldowns[key] = time.monotonic() + ttl_seconds


def is_in_cooldown(name: str) -> bool:
    """True nếu key hoặc cặp (key, model) đang trong thời gian tạm nghỉ."""
    key = f"ai:cd:{name}"
    r = get_redis()
    if r is not None:
        try:
            return r.get(_k(key)) is not None
        except Exception as exc:
            logger.debug("Redis is_in_cooldown lỗi (%s): %s", name, type(exc).__name__)
    with _lock:
        exp = _local_cooldowns.get(key)
        if exp is None:
            return False
        if time.monotonic() >= exp:
            _local_cooldowns.pop(key, None)
            return False
        return True
