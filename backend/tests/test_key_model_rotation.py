"""Kiểm thử cơ chế tự động xoay nhiều API Key + Model dự phòng + Redis Cooldown."""
from __future__ import annotations

import asyncio
import os

import httpx

from app import cache
from app.agent.embeddings import EMBEDDING_DIM, GeminiEmbedder
from app.agent.llm import AdkAgentRunner, RunnerResult
from app.agent.schemas import UserContext, UserRole
from app.config import settings
from tests.test_redis_cache import FakeRedis


def test_adk_rotates_keys_before_downgrading_model_and_uses_redis_cooldown(monkeypatch):
    fake_redis = FakeRedis()
    cache.set_client_override(fake_redis)
    tried: list[tuple[str, str]] = []

    async def fake_run_with_model(self, *, model_name, **kwargs):
        cur_key = os.environ.get("GOOGLE_API_KEY", "")
        tried.append((cur_key, model_name))
        if cur_key == "secret-key-1" and model_name == "model-1":
            raise RuntimeError("429 ResourceExhausted quota exceeded")
        return RunnerResult(text=f"OK {cur_key} {model_name}", iterations_used=1)

    monkeypatch.setattr(AdkAgentRunner, "_run_with_model", fake_run_with_model)
    runner = AdkAgentRunner(
        api_key="secret-key-1",
        fallback_api_keys=["secret-key-2"],
        model="model-1",
        fallback_models=["model-2"],
        timeout_seconds=10.0,
    )
    ctx = UserContext(userId=1, role=UserRole.GUEST, locked=False, localeLanguage="vi")

    # Lượt 1: (key1, model1) bị 429 -> ưu tiên xoay sang (key2, model1) giữ nguyên model tốt nhất
    r1 = asyncio.run(runner.run_turn(user_ctx=ctx, system_instruction="sys", message="hi", history=[], tools=[]))
    assert r1.error_type is None
    assert r1.text == "OK secret-key-2 model-1"
    assert tried == [("secret-key-1", "model-1"), ("secret-key-2", "model-1")]

    # Kiểm tra Redis chỉ lưu fingerprint băm, tuyệt đối không lưu key thật
    for k in fake_redis.store:
        assert "secret-key-1" not in k and "secret-key-2" not in k

    # Lượt 2: (key1, model1) đang cooldown trên Redis -> nhảy thẳng sang (key2, model1) ngay lập tức!
    tried.clear()
    r2 = asyncio.run(runner.run_turn(user_ctx=ctx, system_instruction="sys", message="hi2", history=[], tools=[]))
    assert r2.error_type is None
    assert tried == [("secret-key-2", "model-1")]


def test_adk_auth_error_puts_entire_key_in_cooldown_and_rotates_to_backup(monkeypatch):
    fake_redis = FakeRedis()
    cache.set_client_override(fake_redis)
    tried: list[tuple[str, str]] = []

    async def fake_run_with_model(self, *, model_name, **kwargs):
        cur_key = os.environ.get("GOOGLE_API_KEY", "")
        tried.append((cur_key, model_name))
        if cur_key == "bad-key-1":
            raise RuntimeError("401 Unauthenticated invalid api key")
        return RunnerResult(text="OK from good key", iterations_used=1)

    monkeypatch.setattr(AdkAgentRunner, "_run_with_model", fake_run_with_model)
    runner = AdkAgentRunner(
        api_key="bad-key-1",
        fallback_api_keys=["good-key-2"],
        model="model-1",
        fallback_models=["model-2"],
        timeout_seconds=10.0,
    )
    ctx = UserContext(userId=1, role=UserRole.GUEST, locked=False, localeLanguage="vi")

    r = asyncio.run(runner.run_turn(user_ctx=ctx, system_instruction="sys", message="hi", history=[], tools=[]))
    assert r.error_type is None
    assert r.text == "OK from good key"
    assert tried == [("bad-key-1", "model-1"), ("good-key-2", "model-1")]
    assert cache.is_in_cooldown(f"key:{cache.key_fingerprint('bad-key-1')}") is True


def test_embedder_rotates_keys_on_429_and_caches_cooldown(monkeypatch):
    fake_redis = FakeRedis()
    cache.set_client_override(fake_redis)
    monkeypatch.setattr(settings, "gemini_api_key", "emb-key-1")
    monkeypatch.setattr(settings, "gemini_fallback_api_keys", "emb-key-2")
    tried_keys: list[str] = []

    class FakeResp:
        def __init__(self, status_code: int):
            self.status_code = status_code

        def raise_for_status(self):
            if self.status_code >= 400:
                req = httpx.Request("POST", "https://example.test")
                resp = httpx.Response(self.status_code, request=req)
                raise httpx.HTTPStatusError("err", request=req, response=resp)

        def json(self):
            return {"embedding": {"values": [0.2] * EMBEDDING_DIM}}

    def fake_post(url, json=None, headers=None, timeout=None):
        k = (headers or {}).get("x-goog-api-key", "")
        tried_keys.append(k)
        return FakeResp(429 if k == "emb-key-1" else 200)

    monkeypatch.setattr(httpx, "post", fake_post)
    emb = GeminiEmbedder(model="gemini-embedding-001")
    vec = emb.embed_query("quy định nhận phòng")
    assert vec is not None and len(vec) == EMBEDDING_DIM
    assert tried_keys == ["emb-key-1", "emb-key-2"]
    assert cache.is_in_cooldown(f"emb:{cache.key_fingerprint('emb-key-1')}") is True
