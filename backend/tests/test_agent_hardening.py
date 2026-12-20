"""Kiểm thử 5 điểm khắc phục mức độ cao của AI Travel Agent."""
from __future__ import annotations

import asyncio
from datetime import timedelta
from types import SimpleNamespace

from sqlalchemy import update

from app import cache
from app import models as m
from app import rules
from app.agent.embeddings import MockEmbedder
from app.agent.llm import AdkAgentRunner, RunnerResult
from app.agent.schemas import ActionCard, ActionCardType, AgentErrorType, UserContext, UserRole
from app.agent.tools import (
    _vnd_to_max_usd,
    build_adk_tools,
    tool_search_listings,
    tool_search_policy_clauses,
)
from app.db import SessionLocal


def test_policy_rag_falls_back_to_keyword_when_db_embeddings_are_null():
    """Khi DB chưa có embedding (NULL) nhưng embedder trả về vector, phải fallback sang keyword thay vì trả rỗng."""
    with SessionLocal() as db:
        db.execute(update(m.PolicyClause).values(embedding=None))
        db.commit()

        cards: list[ActionCard] = []
        res = tool_search_policy_clauses(
            db,
            action_cards=cards,
            query="chính sách huỷ phòng hoàn tiền",
            embedder=MockEmbedder(),
        )
        assert res["searchMode"] == "keyword_fallback"
        assert res["totalMatched"] >= 1
        assert len(cards) >= 1


def test_search_listings_action_card_preserves_dates_and_guests():
    """Thẻ OPEN_DETAIL phải giữ nguyên checkInDate, checkOutDate, guestCount, childCount từ câu tìm kiếm."""
    ci = (rules.today() + timedelta(days=10)).isoformat()
    co = (rules.today() + timedelta(days=12)).isoformat()
    cards: list[ActionCard] = []
    with SessionLocal() as db:
        res = tool_search_listings(
            db,
            action_cards=cards,
            check_in=ci,
            check_out=co,
            guests=2,
            children=1,
            limit=3,
        )
    assert res["totalMatched"] >= 1
    assert cards
    first = cards[0]
    assert first.type == ActionCardType.OPEN_DETAIL
    assert first.checkInDate == ci
    assert first.checkOutDate == co
    assert first.guestCount == 2
    assert first.childCount == 1


def test_vnd_to_max_usd_floors_budget_and_guards_small_values():
    """Làm tròn xuống để không vượt ngân sách khách yêu cầu; số nhỏ (<1000) không bị ép về 0 tắt bộ lọc."""
    assert _vnd_to_max_usd(0) == 0
    assert _vnd_to_max_usd(-100) == 0
    assert _vnd_to_max_usd(1_000_000) == 1_000_000 // rules.VND_PER_USD
    assert _vnd_to_max_usd(1_010_000) == 1_000_000 // rules.VND_PER_USD  # không làm tròn lên 41 USD
    assert _vnd_to_max_usd(50) == 50  # không bị ép về 0 (tắt bộ lọc giá)


def test_adk_tools_use_short_lived_sessions_when_db_is_none():
    """Khi db=None, mỗi lần gọi tool mở và đóng 1 session riêng (không giữ mở suốt 25s chờ Gemini)."""
    opened = {"count": 0, "closed": 0}

    class TrackedSession:
        def __init__(self):
            self._s = SessionLocal()
            opened["count"] += 1

        def __enter__(self):
            return self._s

        def __exit__(self, *args):
            self._s.close()
            opened["closed"] += 1

    user_snap = SimpleNamespace(id=1, role="GUEST", locked=False)
    cards: list[ActionCard] = []
    tools = build_adk_tools(None, user_snap, cards, locale="vi", db_factory=TrackedSession)
    search_fn = next(fn for fn in tools if fn.__name__ == "search_listings")

    assert opened["count"] == 0
    res = search_fn(limit=2)
    assert res["totalMatched"] >= 1
    assert opened["count"] == 1
    assert opened["closed"] == 1


def test_adk_runner_falls_back_on_quota_exceeded_and_stops_on_auth_error(monkeypatch):
    """Model chính gặp 429 thì tự chuyển sang model dự phòng; lỗi 401 thì dừng ngay."""
    tried: list[str] = []

    async def fake_run_with_model(self, *, model_name, **kwargs):
        tried.append(model_name)
        if model_name == "model-primary":
            raise RuntimeError("429 ResourceExhausted quota exceeded")
        return RunnerResult(text=f"OK from {model_name}", iterations_used=1)

    monkeypatch.setattr(AdkAgentRunner, "_run_with_model", fake_run_with_model)
    runner = AdkAgentRunner(
        api_key="dummy-key",
        model="model-primary",
        fallback_models=["model-backup-1", "model-backup-2"],
        timeout_seconds=10.0,
    )
    ctx = UserContext(userId=1, role=UserRole.GUEST, locked=False, localeLanguage="vi")
    res = asyncio.run(runner.run_turn(user_ctx=ctx, system_instruction="sys", message="hi", history=[], tools=[]))
    assert res.error_type is None
    assert res.text == "OK from model-backup-1"
    assert tried == ["model-primary", "model-backup-1"]

    # Lỗi 401 (key sai) không thử fallback vô ích (reset cooldown trước khi chạy sub-case 2)
    cache.reset_local_state()
    tried.clear()

    async def fake_auth_fail(self, *, model_name, **kwargs):
        tried.append(model_name)
        raise RuntimeError("401 Unauthenticated invalid api key")

    monkeypatch.setattr(AdkAgentRunner, "_run_with_model", fake_auth_fail)
    res2 = asyncio.run(runner.run_turn(user_ctx=ctx, system_instruction="sys", message="hi", history=[], tools=[]))
    assert res2.error_type == AgentErrorType.UNCONFIGURED_API_KEY
    assert tried == ["model-primary"]
