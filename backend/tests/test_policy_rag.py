"""Automated pytest suite for Phase 2 Policy QA & pgvector Hybrid Retrieval (zero live LLM/Embedding calls)."""
from sqlalchemy import select

from app import models as m
from app import rules
from app.agent.embeddings import MockEmbedder
from app.agent.guardrails import GuardrailGate
from app.agent.orchestrator import _dedupe_cards
from app.agent.schemas import ActionCardType, UserRole
from app.agent.tools import (
    build_adk_tools,
    tool_check_availability_and_quote,
    tool_get_host_summary,
    tool_get_my_bookings,
    tool_search_listings,
    tool_search_policy_clauses,
)
from app.db import SessionLocal
from app.policy_seed import seed_policies


def test_policy_seed_skips_clause_for_listing_outside_fresh_catalog():
    with SessionLocal() as db:
        rows = list(db.scalars(select(m.PolicyClause)).all())
        assert len(rows) == 15
        assert all(r.embedding is not None and len(r.embedding) == 768 for r in rows)

        bali_listing = db.scalar(select(m.Listing).where(m.Listing.name == "Nhà trên cây Balian"))
        bali_clause = db.scalar(select(m.PolicyClause).where(m.PolicyClause.clause_id == "POL-CXL-02"))
        assert bali_listing is None and bali_clause is None


def test_policy_hybrid_search_vi_and_en_and_no_embedding_leaked():
    with SessionLocal() as db:
        # Vietnamese query (pets)
        r_pet = tool_search_policy_clauses(db, query="Tôi mang theo bé cún đi cùng có được không?")
        assert r_pet["searchMode"] == "hybrid_pgvector"
        assert r_pet["totalMatched"] >= 1
        assert r_pet["clauses"][0]["clauseId"] == "POL-RULE-01"
        assert "embedding" not in r_pet["clauses"][0]

        # English query (check-in/out)
        r_en = tool_search_policy_clauses(db, query="What is the standard check-in and check-out time?")
        assert r_en["totalMatched"] >= 1
        assert any(c["clauseId"] == "POL-CHK-01" for c in r_en["clauses"])


def test_policy_listing_overrides_global_for_balian():
    with SessionLocal() as db:
        bali = m.Listing(name="Nhà trên cây Balian", location="Bali, Indonesia, Asia",
                         category="Beach", type="Entire place", price=20)
        db.add(bali)
        db.flush()
        assert seed_policies(db) == 1
        res = tool_search_policy_clauses(
            db,
            query="chính sách hủy phòng hoàn tiền Nhà trên cây Balian",
            listing_id=bali.id,
            limit=5,
        )
        ids = [c["clauseId"] for c in res["clauses"]]
        assert "POL-CXL-02" in ids
        # GLOBAL cancellation clause POL-CXL-01 must be overridden and excluded
        assert "POL-CXL-01" not in ids


def test_policy_abstention_when_below_threshold():
    with SessionLocal() as db:
        res = tool_search_policy_clauses(
            db,
            query="Hệ thống có dịch vụ đưa đón trực thăng và bắn pháo hoa không?",
        )
        assert res["totalMatched"] == 0
        assert res["clauses"] == []


def test_policy_keyword_fallback_when_embedder_fails():
    with SessionLocal() as db:
        failing_embedder = MockEmbedder(fail=True)
        res = tool_search_policy_clauses(
            db,
            query="Can I bring my dog or pet?",
            embedder=failing_embedder,
        )
        assert res["searchMode"] == "keyword_fallback"
        assert res["totalMatched"] >= 1
        assert res["clauses"][0]["clauseId"] == "POL-RULE-01"

        # Unrelated query also abstains cleanly in fallback mode
        empty = tool_search_policy_clauses(
            db,
            query="helicopter fireworks submarine",
            embedder=failing_embedder,
        )
        assert empty["searchMode"] == "keyword_fallback"
        assert empty["clauses"] == []


def test_policy_tool_guardrails_for_guest_host_and_admin():
    assert GuardrailGate.check_tool_call(
        tool_name="search_policy_clauses", role=UserRole.GUEST, locked=False, iterations_used=0
    ).allowed
    assert GuardrailGate.check_tool_call(
        tool_name="search_policy_clauses", role=UserRole.HOST, locked=False, iterations_used=0
    ).allowed
    assert not GuardrailGate.check_tool_call(
        tool_name="search_policy_clauses", role=UserRole.ADMIN, locked=False, iterations_used=0
    ).allowed

    with SessionLocal() as db:
        demo = db.scalar(select(m.User).where(m.User.email == "demo@gmail.com"))
        john = db.scalar(select(m.User).where(m.User.email == "john@gmail.com"))
        guest_names = [fn.__name__ for fn in build_adk_tools(db, demo, [])]
        host_names = [fn.__name__ for fn in build_adk_tools(db, john, [])]
        assert "search_policy_clauses" in guest_names and len(guest_names) == 5
        assert "search_policy_clauses" in host_names and len(host_names) == 6


def test_action_cards_complete_with_image_policy_and_host_report():
    with SessionLocal() as db:
        demo = db.scalar(select(m.User).where(m.User.email == "demo@gmail.com"))
        john = db.scalar(select(m.User).where(m.User.email == "john@gmail.com"))
        first = db.scalar(select(m.Listing).order_by(m.Listing.id))

        # 1. OPEN_DETAIL, OPEN_CONFIRM, OPEN_BOOKINGS include image thumbnail
        detail_cards = []
        tool_search_listings(db, action_cards=detail_cards, category="Beach", limit=2)
        assert detail_cards and all(c.image for c in detail_cards)

        confirm_cards = []
        tool_check_availability_and_quote(
            db, demo, action_cards=confirm_cards, listing_id=first.id,
            check_in=rules.add_days(35).isoformat(), check_out=rules.add_days(37).isoformat(), guests=2
        )
        assert len(confirm_cards) == 1 and confirm_cards[0].type == ActionCardType.OPEN_CONFIRM
        assert confirm_cards[0].image == first.image

        booking_cards = []
        tool_get_my_bookings(db, demo, action_cards=booking_cards, status="ALL")
        assert booking_cards and all(c.image for c in booking_cards)

        # 2. OPEN_POLICY emitted with clauseId and deduped properly by clauseId
        policy_cards = []
        tool_search_policy_clauses(db, action_cards=policy_cards, query="thú cưng chó mèo")
        tool_search_policy_clauses(db, action_cards=policy_cards, query="giờ nhận phòng trả phòng check-in")
        tool_search_policy_clauses(db, action_cards=policy_cards, query="thú cưng chó mèo")  # duplicate
        deduped = _dedupe_cards(policy_cards)
        clause_ids = [c.clauseId for c in deduped if c.type == ActionCardType.OPEN_POLICY]
        assert "POL-RULE-01" in clause_ids and "POL-CHK-01" in clause_ids
        assert len(clause_ids) == len(set(clause_ids))

        # 3. OPEN_HOST_REPORT emitted for HOST
        host_cards = []
        tool_get_host_summary(db, john, action_cards=host_cards)
        assert len(host_cards) == 1
        assert host_cards[0].type == ActionCardType.OPEN_HOST_REPORT
        assert host_cards[0].priceOrBadge.startswith("$")


def test_get_policy_clause_endpoint(client, demo):
    # Requires JWT
    assert client.get("/api/v1/agent/policies/POL-CXL-03").status_code == 401

    # Valid clause lookup (case-insensitive)
    r = client.get("/api/v1/agent/policies/pol-cxl-03", headers=demo)
    assert r.status_code == 200
    body = r.json()
    assert body["clauseId"] == "POL-CXL-03"
    assert body["scope"] == "GLOBAL"
    assert "100%" in body["exactText"]

    # Unknown clause returns 404
    assert client.get("/api/v1/agent/policies/POL-UNKNOWN-99", headers=demo).status_code == 404
