"""Giới hạn số tin nhắn gửi trợ lý AI theo từng người dùng (Redis Lua atomic, fallback RAM khi không có Redis)."""
import threading
import time
from collections import defaultdict, deque

from .. import cache

_lock = threading.Lock()
_hits: dict[int, deque[float]] = defaultdict(deque)


def allow(user_id: int, per_minute: int, per_hour: int, now: float | None = None) -> bool:
    """True nếu còn lượt (và ghi nhận lượt này); False nếu vượt giới hạn (không ghi nhận)."""
    if now is None:
        redis_res = cache.sliding_window_allow(f"rl:agent:{user_id}", per_minute, per_hour)
        if redis_res is not None:
            return redis_res
    t = time.monotonic() if now is None else now
    with _lock:
        q = _hits[user_id]
        while q and t - q[0] >= 3600:
            q.popleft()
        last_minute = sum(1 for x in q if t - x < 60)
        if len(q) >= per_hour or last_minute >= per_minute:
            return False
        q.append(t)
        return True


def reset() -> None:
    with _lock:
        _hits.clear()
