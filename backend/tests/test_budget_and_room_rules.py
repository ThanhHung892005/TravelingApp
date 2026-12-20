"""Kiểm thử các công thức deterministic tối ưu ngân sách và chia phòng trong rules.py & tools.py."""
from __future__ import annotations

from app import rules
from app.agent.schemas import ActionCard
from app.agent.tools import tool_search_listings
from app.db import SessionLocal


def test_max_nightly_usd_for_total_budget_exact_boundary():
    """Giá/đêm USD trả về phải đảm bảo to_vnd(total(price, nights)) <= budget và price+1 vượt budget."""
    for budget, n in [(3_000_000, 3), (1_500_000, 2), (5_000_000, 4), (500_000, 1)]:
        cap_usd = rules.max_nightly_usd_for_total_budget(budget, n)
        assert cap_usd > 0
        assert rules.to_vnd(rules.total(cap_usd, n)) <= budget
        assert rules.to_vnd(rules.total(cap_usd + 1, n)) > budget

    assert rules.max_nightly_usd_for_total_budget(0, 3) == 0
    assert rules.max_nightly_usd_for_total_budget(10_000, 3) == 0


def test_per_person_budget_and_trip_cost_breakdown():
    # 5 người, tối đa 300.000đ/người/đêm -> 1.500.000đ/đêm -> 60 USD
    assert rules.max_nightly_usd_for_per_person(300_000, 5) == 60
    assert rules.max_nightly_usd_for_per_person(0, 5) == 0

    bd = rules.trip_cost_breakdown_vnd(40, nights_count=3, guests=5)
    assert bd["nightlyVnd"] == 1_000_000
    assert bd["roomVnd"] == 3_000_000
    assert bd["serviceFeeVnd"] == 300_000
    assert bd["totalVnd"] == 3_300_000
    assert bd["perGuestTotalVnd"] == 660_000
    assert bd["perGuestPerNightVnd"] == 220_000


def test_recommend_room_layout_for_groups_and_families():
    # 5 người lớn -> tiết kiệm 2 PN, thoải mái 3 PN, không cần tách nhiều căn (max 6)
    g5 = rules.recommend_room_layout(5, children=0)
    assert g5["adults"] == 5 and g5["children"] == 0
    assert g5["minBedrooms"] == 2 and g5["comfortableBedrooms"] == 3
    assert g5["privateRoomsIf2PerRoom"] == 3
    assert g5["needsMultipleUnits"] is False and g5["minUnitsSuggested"] == 1

    # 3 người lớn + 2 trẻ em -> thoải mái 2 PN (gia đình), tối thiểu 3 giường
    fam = rules.recommend_room_layout(5, children=2)
    assert fam["adults"] == 3 and fam["children"] == 2
    assert fam["comfortableBedrooms"] == 2 and fam["minBeds"] == 3

    # 8 người lớn -> vượt sức chứa 1 căn (6) -> gợi ý ít nhất 2 căn
    g8 = rules.recommend_room_layout(8, children=0)
    assert g8["needsMultipleUnits"] is True and g8["minUnitsSuggested"] == 2


def test_search_listings_with_total_budget_bedrooms_and_room_advice():
    with SessionLocal() as db:
        # 1. Lọc theo tổng ngân sách 3 triệu cho 3 đêm (gồm phí 10%)
        cards: list[ActionCard] = []
        res = tool_search_listings(db, action_cards=cards, nights=3, max_total_budget=3_000_000, limit=10)
        assert res["totalMatched"] >= 1
        for item in res["listings"]:
            assert item["estimatedCost"]["totalVnd"] <= 3_000_000
            assert "bedrooms" in item and "beds" in item

        # 2. Ngân sách quá thấp -> trả 0 kết quả + budgetTooLow=True (không tắt bộ lọc)
        low = tool_search_listings(db, action_cards=[], nights=3, max_total_budget=50_000)
        assert low["totalMatched"] == 0 and low["budgetTooLow"] is True

        # 3. Lọc nhóm 5 người + tối thiểu 2 phòng ngủ -> có roomAdvice và tất cả đều >= 2 PN
        g5 = tool_search_listings(db, action_cards=[], guests=5, min_bedrooms=2, nights=2)
        assert g5["roomAdvice"]["minBedrooms"] == 2 and g5["roomAdvice"]["comfortableBedrooms"] == 3
        assert g5["totalMatched"] >= 1
        for item in g5["listings"]:
            assert item["bedrooms"] >= 2
            assert item["estimatedCost"]["perGuestPerNightVnd"] > 0

        # 4. Nhóm 8 người vượt sức chứa 1 căn -> trả multiUnitHint=True
        g8 = tool_search_listings(db, action_cards=[], guests=8)
        assert g8["totalMatched"] == 0
        assert g8["roomAdvice"]["needsMultipleUnits"] is True
        assert g8["multiUnitHint"] is True
