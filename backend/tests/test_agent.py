"""Comprehensive pytest suite for the Backend AI Travel Agent (Google ADK + FastAPI).

Uses MockAgentRunner so ZERO live Gemini API calls are made during tests.
"""
from datetime import date, timedelta
from types import SimpleNamespace

import pytest
from sqlalchemy import select

from app import models as m
from app import rules
from app.agent.guardrails import GuardrailGate, MAX_ITERATIONS
from app.agent.llm import MockAgentRunner, RunnerResult
from app.agent.mapper import effective_booking_status, map_booking_summary, map_listing_summary
from app.agent.orchestrator import detect_locale
from app.agent.schemas import ActionCardType, AgentErrorType, ShortcutActionType, UserRole
from app.agent.tools import (
    normalize_amenities,
    tool_calculate_refund_preview,
    tool_check_availability_and_quote,
    tool_get_host_summary,
    tool_get_my_bookings,
    tool_search_listings,
)
from app.db import SessionLocal
from app.routers.agent import set_runner_override

API = "/api/v1"


@pytest.fixture(autouse=True)
def reset_runner():
    set_runner_override(None)
    yield
    set_runner_override(None)


def d(n: int) -> str:
    return (date.today() + timedelta(days=n)).isoformat()


# ---------- 1. Guardrails & Mapper (Pure Unit Tests) ----------
def test_guardrails_rbac_readonly_and_iterations():
    assert GuardrailGate.check_tool_call(tool_name="search_listings", role=UserRole.GUEST, locked=False, iterations_used=0).allowed
    assert not GuardrailGate.check_tool_call(tool_name="get_host_summary", role=UserRole.GUEST, locked=False, iterations_used=0).allowed
    assert GuardrailGate.check_tool_call(tool_name="get_host_summary", role=UserRole.HOST, locked=False, iterations_used=0).allowed
    assert not GuardrailGate.check_tool_call(tool_name="create_booking", role=UserRole.GUEST, locked=False, iterations_used=0).allowed
    assert not GuardrailGate.check_tool_call(tool_name="cancel_booking", role=UserRole.HOST, locked=False, iterations_used=0).allowed
    assert not GuardrailGate.check_tool_call(tool_name="search_listings", role=UserRole.GUEST, locked=True, iterations_used=0).allowed
    assert not GuardrailGate.check_tool_call(tool_name="search_listings", role=UserRole.ADMIN, locked=False, iterations_used=0).allowed
    assert not GuardrailGate.check_tool_call(tool_name="search_listings", role=UserRole.GUEST, locked=False, iterations_used=MAX_ITERATIONS).allowed

    # ADK before_tool_callback hook increments iterations and blocks on cap / role
    ctx = SimpleNamespace(state={"role": "GUEST", "locked": False, "iterations": 0})
    assert GuardrailGate.adk_before_tool_callback(SimpleNamespace(name="search_listings"), {}, ctx) is None
    assert ctx.state["iterations"] == 1
    blocked = GuardrailGate.adk_before_tool_callback(SimpleNamespace(name="get_host_summary"), {}, ctx)
    assert blocked is not None and blocked["error"] == "HOST_ROLE_REQUIRED"


def test_amenity_normalization_and_locale_detection():
    assert normalize_amenities(["Wi-Fi", "hồ bơi", "Bếp", "wifi"]) == ["Wifi", "Pool", "Kitchen"]
    assert detect_locale("Tìm chỗ ở gần biển dưới $50") == "vi"
    assert detect_locale("Find beach cabins for 2 guests") == "en"


def test_mapper_strips_sensitive_fields_and_projects_effective_status():
    with SessionLocal() as db:
        u = db.scalar(select(m.User).where(m.User.email == "demo@gmail.com"))
        u.avatar = "BASE64_SECRET_AVATAR"
        u.demo_mobile = "+12025550101"
        db.commit()

        l = db.get(m.Listing, 1)
        dto = map_listing_summary(l)
        serialized = str(dto)
        assert "password_hash" not in serialized and "BASE64_SECRET_AVATAR" not in serialized and "+12025550101" not in serialized

        past_paid = m.Booking(
            id=999,
            user_id=u.id,
            listing_id=1,
            check_in=rules.add_days(-5),
            check_out=rules.add_days(-2),
            guests=2,
            total=50,
            status="PAID",
        )
        assert effective_booking_status(past_paid) == "COMPLETED"
        b_dto = map_booking_summary(past_paid, "Test")
        assert b_dto["status"] == "COMPLETED"


# ---------- 2. Tool 1: search_listings ----------
def test_tool_search_listings_filters_and_cards():
    with SessionLocal() as db:
        cards = []
        res = tool_search_listings(
            db,
            action_cards=cards,
            category="Beach",
            amenities=["Wi-Fi", "hồ bơi"],
            max_price=120,
            sort="price_asc",
            limit=5,
        )
        assert res["totalMatched"] >= 1
        assert all("Wifi" in x["amenities"] and "Pool" in x["amenities"] for x in res["listings"])
        prices = [x["price"] for x in res["listings"]]
        assert prices == sorted(prices)
        assert all(c.type == ActionCardType.OPEN_DETAIL for c in cards)

        # Diacritic-insensitive query
        cards2 = []
        res2 = tool_search_listings(db, action_cards=cards2, query="Đà Lạt")
        assert any("Da Lat" in x["location"] for x in res2["listings"])


# ---------- 3. Tool 2: check_availability_and_quote ----------
def test_tool_check_availability_and_quote_rules():
    with SessionLocal() as db:
        demo = db.scalar(select(m.User).where(m.User.email == "demo@gmail.com"))
        john = db.scalar(select(m.User).where(m.User.email == "john@gmail.com"))
        eli = db.scalar(select(m.User).where(m.User.email == "elizabeth@gmail.com"))

        # Available listing #2 ($20/night) for 3 nights = $70 USD
        cards = []
        ok = tool_check_availability_and_quote(db, eli, action_cards=cards, listing_id=2, check_in=d(20), check_out=d(23), guests=2)
        assert ok["available"] is True and ok["reasonCode"] == "AVAILABLE"
        assert ok["priceBreakdown"]["totalPrice"] == rules.total(20, 3)
        assert ok["priceBreakdown"]["currency"] == "USD"
        assert len(cards) == 1 and cards[0].type == ActionCardType.OPEN_CONFIRM

        # Own listing rejected for HOST John
        own = tool_check_availability_and_quote(db, john, action_cards=[], listing_id=2, check_in=d(20), check_out=d(23), guests=2)
        assert own["available"] is False and own["reasonCode"] == "OWN_LISTING"

        # Exceeds capacity
        cap = tool_check_availability_and_quote(db, eli, action_cards=[], listing_id=2, check_in=d(20), check_out=d(23), guests=5)
        assert cap["available"] is False and cap["reasonCode"] == "EXCEEDS_CAPACITY"

        # Past date & inverted date
        assert tool_check_availability_and_quote(db, eli, action_cards=[], listing_id=2, check_in=d(-2), check_out=d(1), guests=2)["reasonCode"] == "PAST_DATE"
        assert tool_check_availability_and_quote(db, eli, action_cards=[], listing_id=2, check_in=d(10), check_out=d(10), guests=2)["reasonCode"] == "INVALID_DATE_RANGE"

        # Booking conflict (demo has PAID booking on listing #1 from d(10) to d(13))
        conflict = tool_check_availability_and_quote(db, eli, action_cards=[], listing_id=1, check_in=d(11), check_out=d(12), guests=2)
        assert conflict["available"] is False and conflict["reasonCode"] == "BOOKING_CONFLICT"

        # User overlap (demo already booked d(10)..d(13) on listing #1, tries the SAME listing again)
        overlap = tool_check_availability_and_quote(db, demo, action_cards=[], listing_id=1, check_in=d(11), check_out=d(12), guests=2)
        assert overlap["available"] is False and overlap["reasonCode"] == "USER_OVERLAP"

        # Blocked by host
        db.add(m.BlockedDate(listing_id=2, date_from=rules.add_days(40), date_to=rules.add_days(45)))
        db.commit()
        blocked = tool_check_availability_and_quote(db, eli, action_cards=[], listing_id=2, check_in=d(41), check_out=d(43), guests=2)
        assert blocked["available"] is False and blocked["reasonCode"] == "BLOCKED_BY_HOST"


# ---------- 4. Tools 3 & 4: get_my_bookings & calculate_refund_preview ----------
def test_tool_bookings_and_timezone_refund_readonly():
    with SessionLocal() as db:
        demo = db.scalar(select(m.User).where(m.User.email == "demo@gmail.com"))
        eli = db.scalar(select(m.User).where(m.User.email == "elizabeth@gmail.com"))

        cards = []
        mine = tool_get_my_bookings(db, demo, action_cards=cards, status="ALL")
        assert mine["totalCount"] == 3
        paid = next(b for b in mine["bookings"] if b["status"] == "PAID")
        cancelled = next(b for b in mine["bookings"] if b["status"] == "CANCELLED")
        completed = next(b for b in mine["bookings"] if b["status"] == "COMPLETED")

        # Valid refund preview on PAID booking (mutated=False, DB untouched)
        rcards = []
        prev = tool_calculate_refund_preview(db, demo, action_cards=rcards, booking_id=paid["bookingId"])
        assert prev["eligible"] is True and prev["mutated"] is False and prev["refundTierPercent"] == 100
        assert db.get(m.Booking, paid["bookingId"]).status == "PAID"
        assert len(rcards) == 1 and rcards[0].type == ActionCardType.OPEN_BOOKINGS and rcards[0].bookingId == paid["bookingId"]

        # Bali policy (local-bali-demo-v2, Asia/Makassar): 5 days before check-in -> 50% (not 100%!)
        bali_booking = m.Booking(
            user_id=eli.id,
            listing_id=1,
            check_in=rules.add_days(5),
            check_out=rules.add_days(7),
            guests=2,
            total=100,
            status="PAID",
            policy_version=rules.POLICY_BALI,
            policy_zone="Asia/Makassar",
            device_policy_zone=False,
        )
        db.add(bali_booking)
        db.commit()
        bali_prev = tool_calculate_refund_preview(db, eli, action_cards=[], booking_id=bali_booking.id)
        assert bali_prev["eligible"] is True and bali_prev["refundTierPercent"] == 50 and bali_prev["refundAmount"] == 50.0
        assert bali_prev["policyVersion"] == rules.POLICY_BALI and bali_prev["policyZone"] == "Asia/Makassar"

        # Already cancelled, completed, and cross-user unauthorized
        assert tool_calculate_refund_preview(db, demo, action_cards=[], booking_id=cancelled["bookingId"])["reasonCode"] == "ALREADY_CANCELLED"
        assert tool_calculate_refund_preview(db, demo, action_cards=[], booking_id=completed["bookingId"])["reasonCode"] == "PAST_BOOKING"
        assert tool_calculate_refund_preview(db, eli, action_cards=[], booking_id=paid["bookingId"])["reasonCode"] == "NOT_FOUND_OR_UNAUTHORIZED"


# ---------- 5. Tool 5: get_host_summary ----------
def test_tool_get_host_summary_isolation():
    with SessionLocal() as db:
        demo = db.scalar(select(m.User).where(m.User.email == "demo@gmail.com"))
        john = db.scalar(select(m.User).where(m.User.email == "john@gmail.com"))

        denied = tool_get_host_summary(db, demo)
        assert denied["authorized"] is False

        summary = tool_get_host_summary(db, john)
        assert summary["authorized"] is True
        assert summary["propertyCount"] == 31
        assert summary["reviewCount"] == 8
        assert summary["totalBookings"] == 3
        assert summary["totalRevenue"] == 175.0 + 70.0  # COMPLETED + PAID (CANCELLED was 100% refunded)

        # Unowned listing refused
        assert tool_get_host_summary(db, john, listing_id=9999)["authorized"] is False


# ---------- 6. Endpoint POST /api/v1/agent/chat (MockAgentRunner) ----------
def test_agent_chat_endpoint_auth_rbac_and_fallbacks(client, demo, john, admin):
    # Unauthenticated -> 401; ADMIN -> 403
    assert client.post(f"{API}/agent/chat", json={"message": "hi"}).status_code == 401
    assert client.post(f"{API}/agent/chat", headers=admin, json={"message": "hi"}).status_code == 403

    # Unconfigured API key -> HTTP 200 with structured UNCONFIGURED_API_KEY + role-filtered shortcuts
    set_runner_override(MockAgentRunner(canned_result=RunnerResult(error_type=AgentErrorType.UNCONFIGURED_API_KEY)))
    r_guest = client.post(f"{API}/agent/chat", headers=demo, json={"message": "Tìm phòng biển"})
    assert r_guest.status_code == 200
    g_body = r_guest.json()
    assert g_body["errorType"] == "UNCONFIGURED_API_KEY"
    assert g_body["retryablePrompt"] == "Tìm phòng biển"
    assert ShortcutActionType.OPEN_HOST_SUMMARY.value not in [s["actionType"] for s in g_body["quickShortcuts"]]

    r_host = client.post(f"{API}/agent/chat", headers=john, json={"message": "Show host summary"})
    assert r_host.status_code == 200
    h_body = r_host.json()
    assert ShortcutActionType.OPEN_HOST_SUMMARY.value in [s["actionType"] for s in h_body["quickShortcuts"]]

    # Quota 429 & Timeout
    set_runner_override(MockAgentRunner(canned_result=RunnerResult(error_type=AgentErrorType.QUOTA_EXCEEDED)))
    assert client.post(f"{API}/agent/chat", headers=demo, json={"message": "Find stays"}).json()["errorType"] == "QUOTA_EXCEEDED"
    set_runner_override(MockAgentRunner(canned_result=RunnerResult(error_type=AgentErrorType.TIMEOUT)))
    assert client.post(f"{API}/agent/chat", headers=demo, json={"message": "Find stays"}).json()["errorType"] == "TIMEOUT"


def test_agent_chat_endpoint_executes_tools_and_clamps_history(client, demo):
    def scripted_handler(*, user_ctx, message, history, tools):
        assert len(history) == 10  # clamped from 14
        assert "get_host_summary" not in [fn.__name__ for fn in tools]
        search_fn = next(fn for fn in tools if fn.__name__ == "search_listings")
        res = search_fn(category="Beach", limit=2)
        return RunnerResult(text=f"Tìm thấy {res['totalMatched']} chỗ ở gần biển.", iterations_used=1)

    mock = MockAgentRunner(handler=scripted_handler)
    set_runner_override(mock)
    long_history = [{"sender": "USER" if i % 2 == 0 else "ASSISTANT", "text": f"m{i}"} for i in range(14)]
    r = client.post(f"{API}/agent/chat", headers=demo, json={"message": "Tìm chỗ ở gần biển", "history": long_history})
    assert r.status_code == 200
    body = r.json()
    assert body["errorType"] is None
    assert body["iterationsUsed"] == 1
    assert len(body["actionCards"]) == 2
    assert all(c["type"] == "OPEN_DETAIL" for c in body["actionCards"])


def test_tool_input_hardening_and_edge_cases():
    with SessionLocal() as db:
        demo = db.scalar(select(m.User).where(m.User.email == "demo@gmail.com"))
        john = db.scalar(select(m.User).where(m.User.email == "john@gmail.com"))
        first = db.scalar(select(m.Listing).order_by(m.Listing.id))

        # 1. Case-insensitive / Vietnamese category & type normalization + partial date warning
        cards = []
        res = tool_search_listings(
            db,
            action_cards=cards,
            category="biển",
            type_="entire place",
            check_in=rules.add_days(10).isoformat(),
            check_out="",
            limit=3,
        )
        assert res["totalMatched"] > 0
        assert all(l["category"] == "Beach" and l["type"] == "Entire place" for l in res["listings"])
        assert res.get("dateFilterIgnored") is True

        # 2. Host summary with listing_id=0 treats 0 as "all owned properties" (not LISTING_NOT_OWNED)
        h_zero = tool_get_host_summary(db, john, listing_id=0)
        assert h_zero["authorized"] is True
        assert h_zero["propertyCount"] == 31
        assert len(h_zero["revenueByMonth"]) >= 1

        # 3. Invalid/None IDs and guests never raise TypeError/SQLAlchemy errors
        ci = rules.add_days(30).isoformat()
        co = rules.add_days(32).isoformat()
        assert tool_check_availability_and_quote(db, demo, action_cards=[], listing_id=None, check_in=ci, check_out=co, guests=2)["reasonCode"] == "NOT_FOUND"
        assert tool_check_availability_and_quote(db, demo, action_cards=[], listing_id=0, check_in=ci, check_out=co, guests=2)["reasonCode"] == "NOT_FOUND"
        assert tool_check_availability_and_quote(db, demo, action_cards=[], listing_id=first.id, check_in=ci, check_out=co, guests=None)["reasonCode"] == "EXCEEDS_CAPACITY"
        assert tool_check_availability_and_quote(db, demo, action_cards=[], listing_id=first.id, check_in=ci, check_out=co, guests="2")["available"] is True

        # 4. Refund preview with None/0/-1 booking_id safely returns NOT_FOUND_OR_UNAUTHORIZED
        for bad_bid in (None, 0, -5):
            r = tool_calculate_refund_preview(db, demo, action_cards=[], booking_id=bad_bid)
            assert r["eligible"] is False
            assert r["reasonCode"] == "NOT_FOUND_OR_UNAUTHORIZED"
            assert r["mutated"] is False
