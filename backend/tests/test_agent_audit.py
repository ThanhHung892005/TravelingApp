"""Kiểm tra nghiệp vụ trợ lý AI: báo giá vs đặt thật, xem trước hoàn tiền vs huỷ thật, doanh thu, tìm kiếm."""
from datetime import timedelta

from sqlalchemy import select

from app import models as m
from app import rules, services
from app.agent.tools import (
    tool_calculate_refund_preview,
    tool_check_availability_and_quote,
    tool_get_host_summary,
    tool_get_my_bookings,
    tool_search_listings,
)
from app.db import SessionLocal

from tests.conftest import paid

API = "/api/v1"


def d(n: int) -> str:
    return (rules.today() + timedelta(days=n)).isoformat()


def user(db, email):
    return db.scalar(select(m.User).where(m.User.email == email))


def quote(db, u, lid, a, b, guests=2, children=0):
    return tool_check_availability_and_quote(db, u, action_cards=[], listing_id=lid, check_in=d(a),
                                             check_out=d(b), guests=guests, children=children)


# ---------- 1. Báo giá phải khớp số tiền đặt thật ----------
def test_quote_total_is_accepted_by_real_booking(client, eli):
    with SessionLocal() as db:
        u = user(db, "elizabeth@gmail.com")
        q = quote(db, u, 2, 20, 23)
    assert q["available"] and q["priceBreakdown"]["totalPrice"] == rules.total(q["priceBreakdown"]["pricePerNight"], 3)
    body = {"listingId": 2, "checkIn": d(20), "checkOut": d(23), "guests": 2}
    r = client.post(f"{API}/bookings", headers=eli, json=paid(body, expectedTotal=q["priceBreakdown"]["totalPrice"]))
    assert r.status_code in (200, 201), r.text
    assert abs(float(r.json()["total"]) - q["priceBreakdown"]["totalPrice"]) < 0.01


# ---------- 2. Biên ngày ----------
def test_quote_date_edges():
    with SessionLocal() as db:
        u = user(db, "elizabeth@gmail.com")
        assert quote(db, u, 2, 0, 1)["available"] is True                        # nhận phòng hôm nay
        assert quote(db, u, 2, 10, 40)["available"] is True                      # đúng 30 đêm
        assert quote(db, u, 2, 10, 41)["reasonCode"] == "INVALID_DATE_RANGE"     # 31 đêm
        assert quote(db, u, 2, -1, 2)["reasonCode"] == "PAST_DATE"
        assert quote(db, u, 2, 20, 20)["reasonCode"] == "INVALID_DATE_RANGE"
        assert quote(db, u, 2, 400, 402)["reasonCode"] == "INVALID_DATE_RANGE"   # quá 365 ngày
        assert quote(db, u, 9999, 20, 22)["reasonCode"] == "NOT_FOUND"


# ---------- 3. Quyền / trạng thái chỗ ở ----------
def test_quote_blocks_hidden_locked_own_and_busy():
    with SessionLocal() as db:
        eli = user(db, "elizabeth@gmail.com")
        john = user(db, "john@gmail.com")
        assert quote(db, john, 2, 20, 22)["reasonCode"] == "OWN_LISTING"
        db.get(m.Listing, 3).hidden = True
        db.commit()
        assert quote(db, eli, 3, 20, 22)["reasonCode"] == "HIDDEN_OR_HOST_LOCKED"
        john.locked = True
        db.commit()
        assert quote(db, eli, 2, 20, 22)["reasonCode"] == "HIDDEN_OR_HOST_LOCKED"
        john.locked = False
        db.add(m.BlockedDate(listing_id=4, date_from=rules.add_days(30), date_to=rules.add_days(33)))
        db.commit()
        assert quote(db, eli, 4, 31, 32)["reasonCode"] == "BLOCKED_BY_HOST"
        assert quote(db, eli, 4, 33, 35)["available"] is True                    # liền kề thì vẫn được


# ---------- 4. Báo giá phải báo đúng khi có người khác đang giữ chỗ (GAP đã biết) ----------
def test_quote_respects_other_users_hold():
    with SessionLocal() as db:
        demo, eli = user(db, "demo@gmail.com"), user(db, "elizabeth@gmail.com")
        services.hold_dates(db, demo, 5, rules.add_days(20), rules.add_days(23))
        q = quote(db, eli, 5, 20, 23)
        assert q["available"] is False, "báo giá nói còn trống nhưng đặt thật sẽ bị 409 vì có người đang giữ chỗ"


# ---------- 5. Đơn trùng của chính mình phải ra USER_OVERLAP (không phải BOOKING_CONFLICT) ----------
def test_own_booking_same_dates_reports_user_overlap(client, demo):
    body = {"listingId": 6, "checkIn": d(20), "checkOut": d(23), "guests": 2}
    assert client.post(f"{API}/bookings", headers=demo, json=paid(body)).status_code in (200, 201)
    with SessionLocal() as db:
        q = quote(db, user(db, "demo@gmail.com"), 6, 20, 23)
        assert q["reasonCode"] == "USER_OVERLAP", q["reasonCode"]
        # Cùng ngày nhưng chỗ KHÁC: được đặt (một người đặt nhiều chỗ cùng ngày)
        assert quote(db, user(db, "demo@gmail.com"), 7, 21, 22)["available"] is True


# ---------- 6. Xem trước hoàn tiền phải bằng số tiền huỷ thật ----------
def _make_booking(db, u, listing_id, offset, version="local-demo-v1", zone=None, total=100.0):
    base = rules.local_today(zone)
    b = m.Booking(user_id=u.id, listing_id=listing_id, check_in=base + timedelta(days=offset),
                  check_out=base + timedelta(days=offset + 2), guests=2, total=total, status="PAID",
                  ref_code="1" * 14, nightly_rate=40, service_fee=10, payment_method="x",
                  policy_version=version, policy_zone=zone, device_policy_zone=zone is None)
    db.add(b)
    db.commit()
    return b


def test_refund_preview_equals_real_cancel_for_every_tier():
    with SessionLocal() as db:
        demo = user(db, "demo@gmail.com")
        cases = []
        for i, off in enumerate([0, 1, 2, 3, 5, 9, 10, 30]):
            cases.append(("local-demo-v1", None, off, _make_booking(db, demo, 8 + i, off)))
        for i, off in enumerate([1, 6, 7, 8, 20]):
            cases.append(("local-bali-demo-v2", "Asia/Makassar",
                          off, _make_booking(db, demo, 20 + i, off, "local-bali-demo-v2", "Asia/Makassar")))
        for version, zone, off, b in cases:
            prev = tool_calculate_refund_preview(db, demo, action_cards=[], booking_id=b.id)
            assert prev["eligible"] and prev["mutated"] is False, (version, off, prev)
            real = services.cancel_booking(db, demo, b.id, expected_refund=prev["refundAmount"])
            assert abs(real - prev["refundAmount"]) < 0.01, (version, off, real, prev)
            pct = round(real / 100 * 100)
            assert prev["refundTierPercent"] == pct, (version, off, prev)


def test_refund_preview_edge_statuses_and_ownership():
    with SessionLocal() as db:
        demo, eli = user(db, "demo@gmail.com"), user(db, "elizabeth@gmail.com")
        b = _make_booking(db, demo, 8, 10)
        p = tool_calculate_refund_preview(db, eli, action_cards=[], booking_id=b.id)
        assert p["reasonCode"] == "NOT_FOUND_OR_UNAUTHORIZED" and "refundAmount" not in p   # không lộ đơn người khác
        assert tool_calculate_refund_preview(db, demo, action_cards=[], booking_id=-5)["eligible"] is False
        services.cancel_booking(db, demo, b.id)
        assert tool_calculate_refund_preview(db, demo, action_cards=[], booking_id=b.id)["reasonCode"] == "ALREADY_CANCELLED"
        past = _make_booking(db, demo, 9, -10)
        assert tool_calculate_refund_preview(db, demo, action_cards=[], booking_id=past.id)["reasonCode"] == "PAST_BOOKING"
        ongoing = _make_booking(db, demo, 10, -1)          # đang ở giữa kỳ nghỉ
        assert tool_calculate_refund_preview(db, demo, action_cards=[], booking_id=ongoing.id)["reasonCode"] == "IN_PROGRESS"


# ---------- 7. Doanh thu chủ nhà ----------
def test_host_summary_revenue_matches_rules_and_report():
    with SessionLocal() as db:
        john, demo, eli = user(db, "john@gmail.com"), user(db, "demo@gmail.com"), user(db, "elizabeth@gmail.com")
        b1 = _make_booking(db, demo, 2, 10, total=100.0)                 # PAID sắp tới: tính 100
        b2 = _make_booking(db, eli, 3, 12, total=200.0)
        services.cancel_booking(db, eli, b2.id)                          # huỷ >=3 ngày: hoàn 100% => 0
        b3 = _make_booking(db, eli, 4, 1, total=80.0)
        services.cancel_booking(db, eli, b3.id)                          # huỷ 1 ngày trước: hoàn 50% => giữ 40
        before = tool_get_host_summary(db, john)
        seen = {x["listingId"]: x for x in before["perListing"]}
        assert seen[2]["revenue"] >= 100.0 and seen[3]["revenue"] >= 0.0
        month_sum = round(sum(x["total"] for x in services.revenue_by_month(db, john.id)), 2)
        assert abs(before["totalRevenue"] - month_sum) < 0.01, (before["totalRevenue"], month_sum)
        for bid in (b1.id, b2.id, b3.id):
            assert db.get(m.Booking, bid) is not None
        assert tool_get_host_summary(db, demo)["authorized"] is False             # khách không xem được báo cáo chủ nhà
        assert tool_get_host_summary(db, john, listing_id=999)["error"] == "LISTING_NOT_OWNED"


# ---------- 8. Tìm kiếm ----------
def test_search_excludes_hidden_locked_and_booked():
    with SessionLocal() as db:
        demo = user(db, "demo@gmail.com")

        def found(lid, **kw):
            name = db.get(m.Listing, lid).name
            rows = tool_search_listings(db, action_cards=[], query=name, limit=10, **kw)["listings"]
            return any(x["listingId"] == lid for x in rows)

        assert found(10)
        db.get(m.Listing, 10).hidden = True
        db.commit()
        assert not found(10)                                                     # chỗ ở ẩn không hiện
        _make_booking(db, demo, 12, 20)
        assert not found(12, check_in=d(20), check_out=d(22))                    # đã có đơn trùng ngày
        assert found(12, check_in=d(22), check_out=d(24))                        # liền kề thì còn
        john = user(db, "john@gmail.com")
        total_visible = tool_search_listings(db, action_cards=[])["totalMatched"]
        john_visible = len(db.scalars(select(m.Listing).where(m.Listing.host_id == john.id, m.Listing.hidden.is_(False),
                                                       m.Listing.location.ilike("%Vietnam%"))).all())
        john.locked = True
        db.commit()
        assert tool_search_listings(db, action_cards=[])["totalMatched"] == total_visible - john_visible   # chủ nhà bị khoá: ẩn hết
        john.locked = False
        db.commit()
        assert tool_search_listings(db, action_cards=[], guests=2, check_in=d(30), check_out=d(20))["dateFilterIgnored"]


# ---------- 9. Danh sách đơn chỉ của chính mình ----------
def test_my_bookings_scoped_to_owner():
    with SessionLocal() as db:
        demo, eli = user(db, "demo@gmail.com"), user(db, "elizabeth@gmail.com")
        _make_booking(db, eli, 13, 5)
        mine = tool_get_my_bookings(db, demo, action_cards=[])
        assert all(b["bookingId"] != db.scalar(select(m.Booking.id).where(m.Booking.user_id == eli.id)) for b in mine["bookings"])
        assert mine["totalCount"] == len(db.scalars(select(m.Booking).where(m.Booking.user_id == demo.id)).all())


# ---------- 10. Endpoint: Admin bị chặn, chưa đăng nhập bị chặn ----------
def test_agent_endpoint_access_control(client, admin):
    assert client.post(f"{API}/agent/chat", json={"message": "hi"}).status_code in (401, 403)
    assert client.post(f"{API}/agent/chat", headers=admin, json={"message": "hi"}).status_code == 403
