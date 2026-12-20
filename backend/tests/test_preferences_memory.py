"""Kiểm thử Preference Memory từ mục Yêu thích (ngưỡng >=2, Redis cache + invalidation, exclude_ids)."""
from __future__ import annotations

from sqlalchemy import select

from app import cache
from app import models as m
from app import rules
from app.agent.orchestrator import build_system_instruction
from app.agent.preferences import format_preferences_prompt, get_user_preferences
from app.agent.schemas import ActionCard, ActionCardType, UserContext, UserRole
from app.agent.tools import (
    tool_get_listing_details_and_reviews,
    tool_get_my_favorites,
    tool_search_listings,
)
from app.db import SessionLocal
from tests.test_redis_cache import FakeRedis


def test_preferences_require_at_least_two_favorites_and_invalidate_on_toggle(client, demo):
    fake = FakeRedis()
    cache.set_client_override(fake)

    listings = client.get("/api/v1/listings").json()
    assert len(listings) >= 3
    l1, l2, l3 = listings[0]["id"], listings[1]["id"], listings[2]["id"]

    with SessionLocal() as db:
        u = db.scalar(select(m.User).where(m.User.email == "demo@gmail.com"))
        # Xoá sạch favorites cũ (nếu có) để test từ 0
        db.query(m.Favorite).filter(m.Favorite.user_id == u.id).delete()
        db.commit()
        uid = u.id

    # 0 chỗ yêu thích -> None
    assert get_user_preferences(None, uid) is None
    pref_key = f"{cache.KEY_PREFIX}pref:user:{uid}"
    assert pref_key in fake.store

    # Thả tim 1 chỗ -> cache cũ bị xoá, vẫn chưa đủ 2 chỗ nên trả None
    assert client.post(f"/api/v1/favorites/{l1}/toggle", headers=demo).status_code == 200
    assert pref_key not in fake.store
    assert get_user_preferences(None, uid) is None

    # Thả tim chỗ thứ 2 -> đủ ngưỡng, trả hồ sơ sở thích đầy đủ và lưu Redis
    assert client.post(f"/api/v1/favorites/{l2}/toggle", headers=demo).status_code == 200
    assert pref_key not in fake.store
    prof = get_user_preferences(None, uid)
    assert prof is not None
    assert prof["favoriteCount"] == 2
    assert set(prof["favoritedIds"]) == {l1, l2}
    assert prof["priceMinVnd"] > 0 and prof["priceMaxVnd"] >= prof["priceMinVnd"]
    assert pref_key in fake.store

    # Kiểm tra prompt chứa đầy đủ luật soft prior & chống lặp chỗ cũ
    ctx = UserContext(userId=uid, role=UserRole.GUEST, locked=False, localeLanguage="vi")
    prompt = build_system_instruction(ctx, pref_profile=prof)
    assert "USER PREFERENCE MEMORY" in prompt
    assert "CURRENT INTENT ALWAYS WINS" in prompt
    assert "exclude_ids" in prompt

    # Không có profile -> không bơm block memory
    assert format_preferences_prompt(None, "vi") == ""

    # Bỏ tim 1 chỗ -> cache bị xoá ngay
    assert client.post(f"/api/v1/favorites/{l1}/toggle", headers=demo).status_code == 200
    assert pref_key not in fake.store
    assert get_user_preferences(None, uid) is None


def test_search_listings_exclude_ids_skips_already_favorited():
    with SessionLocal() as db:
        cards: list[ActionCard] = []
        all_res = tool_search_listings(db, action_cards=cards, limit=5)
        ids = [x["listingId"] for x in all_res["listings"]]
        assert len(ids) >= 3

        excluded = ids[:2]
        cards2: list[ActionCard] = []
        filtered = tool_search_listings(db, action_cards=cards2, limit=5, exclude_ids=excluded)
        new_ids = [x["listingId"] for x in filtered["listings"]]
        for eid in excluded:
            assert eid not in new_ids


def test_tool_get_listing_details_and_reviews():
    with SessionLocal() as db:
        domestic = next(l for l in db.query(m.Listing).all() if rules.is_vietnam(l.location))
        cards: list[ActionCard] = []
        res = tool_get_listing_details_and_reviews(db, action_cards=cards, listing_id=domestic.id, review_limit=5)
        assert res["found"] is True
        assert res["listingId"] == domestic.id
        assert res["bedrooms"] >= 1 and res["beds"] >= 1 and res["baths"] >= 1
        assert "description" in res and "reviews" in res
        assert len(cards) == 1 and cards[0].type == ActionCardType.OPEN_DETAIL and cards[0].listingId == domestic.id
        for rv in res["reviews"]:
            assert "password" not in rv and "email" not in rv

        # Chỗ ở không tồn tại -> NOT_FOUND
        missing = tool_get_listing_details_and_reviews(db, action_cards=[], listing_id=999999)
        assert missing["found"] is False and missing["reasonCode"] == "NOT_FOUND"


def test_tool_get_my_favorites_scoped_to_user(client, demo, eli):
    listings = client.get("/api/v1/listings").json()
    l1, l2 = listings[0]["id"], listings[1]["id"]
    with SessionLocal() as db:
        u_demo = db.scalar(select(m.User).where(m.User.email == "demo@gmail.com"))
        u_eli = db.scalar(select(m.User).where(m.User.email == "elizabeth@gmail.com"))
        db.query(m.Favorite).delete()
        db.commit()

    # Demo thích l1, Eli thích l2
    assert client.post(f"/api/v1/favorites/{l1}/toggle", headers=demo).status_code == 200
    assert client.post(f"/api/v1/favorites/{l2}/toggle", headers=eli).status_code == 200

    with SessionLocal() as db:
        u_demo = db.scalar(select(m.User).where(m.User.email == "demo@gmail.com"))
        cards: list[ActionCard] = []
        res = tool_get_my_favorites(db, u_demo, action_cards=cards)
        assert res["totalCount"] == 1
        assert [x["listingId"] for x in res["favorites"]] == [l1]
        assert len(cards) == 1 and cards[0].type == ActionCardType.OPEN_DETAIL and cards[0].listingId == l1
