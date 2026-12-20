"""Trợ lý AI khớp luật V2: phí 10%, người lớn/trẻ em, chữ theo ngôn ngữ, giới hạn lượt gọi."""
from datetime import timedelta

from sqlalchemy import select

from app import models as m
from app import rules
from app.agent import ratelimit
from app.agent.llm import MockAgentRunner, RunnerResult
from app.agent.orchestrator import build_system_instruction
from app.agent.schemas import UserContext, UserRole
from app.agent.tools import tool_check_availability_and_quote, tool_search_listings
from app.config import settings
from app.db import SessionLocal
from app.routers.agent import set_runner_override

API = "/api/v1"


def d(n: int) -> str:
    return (rules.today() + timedelta(days=n)).isoformat()


def test_system_prompt_uses_percent_fee_not_flat_fee():
    text = build_system_instruction(UserContext(userId=1, role=UserRole.GUEST, localeLanguage="en"))
    assert "10%" in text and "$10" not in text
    assert "City" in text and "Rural" in text


def test_quote_respects_adults_and_children_like_real_booking():
    with SessionLocal() as db:
        eli = db.scalar(select(m.User).where(m.User.email == "elizabeth@gmail.com"))
        l = db.get(m.Listing, 2)
        l.guests_max, l.max_adults, l.max_children = 4, 2, 2
        db.commit()

        def quote(guests, children):
            return tool_check_availability_and_quote(db, eli, action_cards=[], listing_id=2, check_in=d(20),
                                                     check_out=d(23), guests=guests, children=children)

        assert quote(3, 0)["reasonCode"] == "EXCEEDS_CAPACITY"       # 3 người lớn > 2 suất người lớn
        assert quote(3, 1)["reasonCode"] == "AVAILABLE"              # 2 người lớn + 1 trẻ em
        assert quote(3, 3)["reasonCode"] == "EXCEEDS_CAPACITY"       # phải có ít nhất 1 người lớn
        assert quote(4, 3)["reasonCode"] == "EXCEEDS_CAPACITY"       # vượt số trẻ em dù tổng 4 khách
        assert quote(5, 1)["reasonCode"] == "EXCEEDS_CAPACITY"       # vượt tổng sức chứa


def test_quote_card_carries_children_and_total_uses_service_fee():
    with SessionLocal() as db:
        eli = db.scalar(select(m.User).where(m.User.email == "elizabeth@gmail.com"))
        l = db.get(m.Listing, 2)
        l.guests_max, l.max_adults, l.max_children = 4, 2, 2
        db.commit()
        cards = []
        r = tool_check_availability_and_quote(db, eli, action_cards=cards, listing_id=2, check_in=d(20),
                                              check_out=d(23), guests=3, children=1)
        assert cards[0].guestCount == 3 and cards[0].childCount == 1
        assert r["priceBreakdown"]["serviceFee"] == rules.fee(l.price * 3)
        assert r["priceBreakdown"]["totalPrice"] == rules.total(l.price, 3)


def test_search_children_filter_and_new_categories():
    with SessionLocal() as db:
        l = db.get(m.Listing, 5)
        l.guests_max, l.max_adults, l.max_children = 4, 1, 2
        db.commit()
        ids = lambda **kw: {x["listingId"] for x in tool_search_listings(db, action_cards=[], limit=50, **kw)["listings"]}
        assert 5 not in ids(guests=3, children=0)
        assert 5 in ids(guests=3, children=2)
        assert 5 not in ids(guests=4, children=3)
        cities = tool_search_listings(db, action_cards=[], category="thành phố", limit=50)["listings"]
        assert cities and all(x["category"] == "City" for x in cities)


def test_action_cards_follow_locale():
    with SessionLocal() as db:
        eli = db.scalar(select(m.User).where(m.User.email == "elizabeth@gmail.com"))
        for loc, night, guests in (("vi", "/đêm", "khách"), ("en", "/night", "guests")):
            cards = []
            result = tool_search_listings(db, action_cards=cards, category="Beach", limit=1, locale=loc)
            assert cards[0].priceOrBadge.endswith(night)
            locality = result["listings"][0]["location"]
            assert "," not in locality and cards[0].subtitle.startswith(locality + " · ")
            cards = []
            tool_check_availability_and_quote(db, eli, action_cards=cards, listing_id=2, check_in=d(20),
                                              check_out=d(23), guests=2, locale=loc)
            assert guests in cards[0].subtitle


def test_ratelimit_window():
    ratelimit.reset()
    assert all(ratelimit.allow(1, 3, 10, now=100.0 + i) for i in range(3))
    assert not ratelimit.allow(1, 3, 10, now=110.0)          # lượt thứ 4 trong 1 phút
    assert ratelimit.allow(2, 3, 10, now=110.0)              # người khác không bị ảnh hưởng
    assert ratelimit.allow(1, 3, 10, now=161.0)              # qua 60 giây thì được lại
    ratelimit.reset()
    assert all(ratelimit.allow(5, 100, 4, now=1000.0 + i * 100) for i in range(4))
    assert not ratelimit.allow(5, 100, 4, now=1500.0)        # hết hạn mức theo giờ
    assert ratelimit.allow(5, 100, 4, now=1000.0 + 3601)


def test_agent_endpoint_returns_429_when_too_fast(client, demo, monkeypatch):
    monkeypatch.setattr(settings, "agent_per_minute", 2)
    set_runner_override(MockAgentRunner(canned_result=RunnerResult(text="OK")))
    try:
        assert client.post(f"{API}/agent/chat", headers=demo, json={"message": "a"}).status_code == 200
        assert client.post(f"{API}/agent/chat", headers=demo, json={"message": "b"}).status_code == 200
        r = client.post(f"{API}/agent/chat", headers=demo, json={"message": "c"})
        assert r.status_code == 429
    finally:
        set_runner_override(None)


def test_llm_view_converts_money_to_vnd_and_labels_to_vietnamese():
    from app.agent.tools import llm_view
    raw = {"listings": [{"price": 45, "type": "Dormitory", "category": "Camping"}],
           "priceBreakdown": {"pricePerNight": 45, "serviceFee": 4.5, "totalPrice": 49.5, "currency": "USD"},
           "refundAmount": 50.0, "rating": 4.8}
    vi = llm_view(raw, "vi")
    assert vi["listings"][0] == {"price": 1125000, "type": "Phòng tập thể", "category": "Cắm trại"}
    assert vi["priceBreakdown"] == {"pricePerNight": 1125000, "serviceFee": 112500,
                                    "totalPrice": 1237500, "currency": "VND"}
    assert vi["refundAmount"] == 1250000 and vi["rating"] == 4.8      # sao không bị đổi
    assert llm_view(raw, "en")["listings"][0]["category"] == "Camping"
    assert raw["priceBreakdown"]["currency"] == "USD"                    # dữ liệu gốc không bị sửa


def test_money_is_vnd():
    assert rules.money(45) == "1.125.000 ₫"
    assert rules.money(0.5) == "12.500 ₫"


def test_prompt_has_today_and_amenities_are_vietnamese():
    from app.agent.orchestrator import build_system_instruction
    from app.agent.schemas import UserContext, UserRole
    from app.agent.tools import llm_view
    text = build_system_instruction(UserContext(userId=1, role=UserRole.GUEST, localeLanguage="vi"))
    assert rules.today().isoformat() in text and "markdown" in text
    assert llm_view({"amenities": ["Outdoor space", "BBQ", "Spa"]}, "vi")["amenities"] == ["Không gian ngoài trời", "Nướng BBQ", "Spa"]
