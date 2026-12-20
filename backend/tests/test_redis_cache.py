"""Kiểm thử hạ tầng Redis cache, rate limit đăng nhập, thu hồi JWT, chặn complete_past và Embedding cache."""
from __future__ import annotations

import time

from app import cache
from app.agent.embeddings import EMBEDDING_DIM, GeminiEmbedder
from app.config import settings
from tests.conftest import login


class FakeRedis:
    """Fake Redis tối giản trong RAM để kiểm thử luồng hit/miss/TTL/NX không cần mạng."""

    def __init__(self):
        self.store: dict[str, str] = {}
        self.ttls: dict[str, int] = {}

    def ping(self) -> bool:
        return True

    def get(self, key: str) -> str | None:
        return self.store.get(key)

    def setex(self, key: str, ttl: int, value: str) -> bool:
        self.store[key] = value
        self.ttls[key] = ttl
        return True

    def set(self, key: str, value: str, nx: bool = False, ex: int | None = None) -> bool:
        if nx and key in self.store:
            return False
        self.store[key] = value
        if ex is not None:
            self.ttls[key] = ex
        return True

    def delete(self, *keys: str) -> int:
        removed = 0
        for k in keys:
            if k in self.store:
                del self.store[k]
                removed += 1
        return removed


class BrokenRedis:
    """Giả lập Redis bị ngắt kết nối để kiểm tra cơ chế fail-open."""

    def ping(self):
        raise ConnectionError("redis down")

    def get(self, key):
        raise ConnectionError("redis down")

    def setex(self, key, ttl, value):
        raise ConnectionError("redis down")

    def set(self, key, value, nx=False, ex=None):
        raise ConnectionError("redis down")

    def delete(self, *keys):
        raise ConnectionError("redis down")

    def eval(self, *args):
        raise ConnectionError("redis down")


def test_health_reports_redis_status(client):
    r = client.get("/health")
    assert r.status_code == 200
    assert r.json() == {"ok": True, "redis": "disabled"}

    cache.set_client_override(FakeRedis())
    assert client.get("/health").json() == {"ok": True, "redis": "ok"}

    cache.set_client_override(BrokenRedis())
    assert client.get("/health").json() == {"ok": True, "redis": "degraded"}


def test_login_rate_limit_blocks_bruteforce_and_resets_on_success(client, monkeypatch):
    monkeypatch.setattr(settings, "login_max_attempts", 3)
    for _ in range(3):
        r = client.post("/api/v1/auth/login", json={"email": "demo@gmail.com", "password": "wrong"})
        assert r.status_code == 401
    r = client.post("/api/v1/auth/login", json={"email": "demo@gmail.com", "password": "1234"})
    assert r.status_code == 429

    # Tài khoản khác không bị ảnh hưởng; đăng nhập đúng sẽ reset bộ đếm
    for _ in range(2):
        assert client.post("/api/v1/auth/login", json={"email": "elizabeth@gmail.com", "password": "wrong"}).status_code == 401
    assert client.post("/api/v1/auth/login", json={"email": "elizabeth@gmail.com", "password": "1234"}).status_code == 200
    assert client.post("/api/v1/auth/login", json={"email": "elizabeth@gmail.com", "password": "1234"}).status_code == 200


def test_password_reset_revokes_previous_jwt(client):
    old_headers = login(client, "demo@gmail.com", "1234")
    assert client.get("/api/v1/auth/me", headers=old_headers).status_code == 200

    otp = client.post("/api/v1/auth/otp/send", json={"email": "demo@gmail.com", "purpose": "RESET"}).json()["devOtp"]
    time.sleep(0.01)
    r = client.post("/api/v1/auth/reset", json={"email": "demo@gmail.com", "otp": otp, "newPassword": "newpass123"})
    assert r.status_code == 200

    # Token cũ phải bị từ chối ngay
    assert client.get("/api/v1/auth/me", headers=old_headers).status_code == 401

    # Đăng nhập lại bằng mật khẩu mới cấp token mới hoạt động bình thường
    time.sleep(0.01)
    new_headers = login(client, "demo@gmail.com", "newpass123")
    assert client.get("/api/v1/auth/me", headers=new_headers).status_code == 200


def test_run_once_per_window_guards_repeated_jobs():
    fake = FakeRedis()
    cache.set_client_override(fake)
    assert cache.run_once_per_window("job:complete_past:2026-12-20", 86400) is True
    assert cache.run_once_per_window("job:complete_past:2026-12-20", 86400) is False
    assert fake.ttls[f"{cache.KEY_PREFIX}job:complete_past:2026-12-20"] == 86400


def test_listing_detail_avatar_and_unread_cache_with_invalidation(client, demo):
    fake = FakeRedis()
    cache.set_client_override(fake)
    lid = client.get("/api/v1/listings").json()[0]["id"]

    # 1. Listing detail & reviews được cache
    assert client.get(f"/api/v1/listings/{lid}").status_code == 200
    assert f"{cache.KEY_PREFIX}cache:listing:{lid}" in fake.store
    assert client.get(f"/api/v1/listings/{lid}/reviews").status_code == 200
    assert f"{cache.KEY_PREFIX}cache:reviews:{lid}" in fake.store

    # 2. Avatar được cache và bị xoá khi cập nhật hồ sơ
    assert client.get("/api/v1/auth/me/avatar", headers=demo).status_code == 200
    avatar_keys = [k for k in fake.store if "cache:avatar:" in k]
    assert len(avatar_keys) == 1
    assert client.put("/api/v1/auth/me/profile", headers=demo, json={"avatar": "abc123"}).status_code == 200
    assert avatar_keys[0] not in fake.store

    # 3. Unread-count được cache và bị xoá khi đánh dấu đã đọc
    assert client.get("/api/v1/notifications/unread-count", headers=demo).status_code == 200
    unread_keys = [k for k in fake.store if "cache:unread:" in k]
    assert len(unread_keys) == 1
    assert client.post("/api/v1/notifications/read", headers=demo, json={"id": 0}).status_code == 200
    assert unread_keys[0] not in fake.store


def test_embedding_cache_avoids_second_http_call(monkeypatch):
    fake = FakeRedis()
    cache.set_client_override(fake)
    calls = {"count": 0}

    class FakeResp:
        def raise_for_status(self):
            pass

        def json(self):
            return {"embedding": {"values": [0.1] * EMBEDDING_DIM}}

    def fake_post(url, json=None, headers=None, timeout=None):
        calls["count"] += 1
        return FakeResp()

    import httpx

    monkeypatch.setattr(httpx, "post", fake_post)
    emb = GeminiEmbedder(api_key="dummy-key", model="gemini-embedding-001")

    v1 = emb.embed_query("chính sách huỷ phòng")
    v2 = emb.embed_query("chính sách huỷ phòng")
    assert v1 == v2 and len(v1) == EMBEDDING_DIM
    assert calls["count"] == 1


def test_fail_open_when_redis_is_down(client, demo):
    cache.set_client_override(BrokenRedis())
    lid = client.get("/api/v1/listings").json()[0]["id"]
    assert client.get(f"/api/v1/listings/{lid}").status_code == 200
    assert client.get("/api/v1/notifications/unread-count", headers=demo).status_code == 200
