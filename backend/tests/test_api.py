from datetime import date, timedelta
from decimal import Decimal

from sqlalchemy import text

from app import rules
from app.db import engine
from app.main import init_db
from tests.conftest import login

from tests.conftest import paid

API = "/api/v1"


def d(n):
    return (date.today() + timedelta(days=n)).isoformat()


def book(client, h, listing, a, b, guests=2):
    return client.post(f"{API}/bookings", headers=h,
                       json=paid({"listingId": listing, "checkIn": d(a), "checkOut": d(b), "guests": guests}))


# ---------- Quy tắc thuần ----------
def test_rules():
    assert rules.total(20, 3) == 66
    assert rules.refund(100, 3) == 100 and rules.refund(100, 2) == 50 and rules.refund(100, 0) == 0
    assert rules.is_valid_email("A.b@Gmail.com") and not rules.is_valid_email("a@yahoo.com")
    assert rules.strip_accents("Đà Lạt") == "Da Lat"
    t = date(2026, 1, 1)
    assert rules.is_valid_stay(t, t + timedelta(days=30), t) and not rules.is_valid_stay(t, t + timedelta(days=31), t)
    assert not rules.is_valid_block(t, t + timedelta(days=91), t)


# ---------- Auth ----------
def test_login_and_authz(client):
    assert client.post(f"{API}/auth/login", json={"email": "DEMO@gmail.com", "password": "1234"}).status_code == 200
    assert client.post(f"{API}/auth/login", json={"email": "demo@gmail.com", "password": "x"}).status_code == 401
    assert client.get(f"{API}/bookings/me").status_code == 401
    assert client.get(f"{API}/bookings/me", headers={"Authorization": "Bearer abc"}).status_code == 401


def test_register_otp_flow(client):
    assert client.post(f"{API}/auth/register", json={
        "email": "new1@gmail.com", "name": "Moi", "password": "abcd", "otp": "0000"}).status_code == 400
    r = client.post(f"{API}/auth/otp/send", json={"email": "new1@gmail.com", "purpose": "REGISTER"})
    code = r.json()["devOtp"]
    bad = client.post(f"{API}/auth/register", json={"email": "new1@gmail.com", "name": "Moi",
                                                    "password": "abcd", "otp": "0000" if code != "0000" else "1111"})
    assert bad.status_code == 400
    ok = client.post(f"{API}/auth/register", json={"email": "new1@gmail.com", "name": "Moi",
                                                   "password": "abcd", "otp": code})
    assert ok.status_code == 200 and ok.json()["user"]["role"] == "GUEST"
    # mã dùng một lần
    assert client.post(f"{API}/auth/register", json={"email": "new1@gmail.com", "name": "Moi",
                                                     "password": "abcd", "otp": code}).status_code in (400, 409)
    # email trùng báo sớm; không phải gmail bị từ chối
    assert client.post(f"{API}/auth/otp/send", json={"email": "demo@gmail.com", "purpose": "REGISTER"}).status_code == 409
    assert client.post(f"{API}/auth/otp/send", json={"email": "x@yahoo.com", "purpose": "REGISTER"}).status_code == 400


def test_otp_lockout_after_tries(client):
    client.post(f"{API}/auth/otp/send", json={"email": "new2@gmail.com", "purpose": "REGISTER"})
    codes = []
    for i in range(6):
        r = client.post(f"{API}/auth/register", json={"email": "new2@gmail.com", "name": "Moi",
                                                      "password": "abcd", "otp": "0000"})
        codes.append(r.status_code)
    assert 429 in codes


def test_reset_password(client):
    code = client.post(f"{API}/auth/otp/send", json={"email": "demo@gmail.com", "purpose": "RESET"}).json()["devOtp"]
    assert client.post(f"{API}/auth/reset", json={"email": "demo@gmail.com", "otp": code,
                                                  "newPassword": "9999"}).status_code == 200
    login(client, "demo@gmail.com", "9999")


# ---------- Chỗ ở ----------
def test_listings_search(client):
    # App chỉ hiện chỗ ở trong Việt Nam: 16 chỗ ở, chỗ ở nước ngoài bị ẩn hẳn
    everything = client.get(f"{API}/listings").json()
    assert len(everything) == 16 and all("Vietnam" in x["location"] for x in everything)
    assert all("," not in x["locality"] for x in everything)
    hoi_an = next(x for x in everything if x["name"] == "Homestay phố cổ Hội An")
    assert hoi_an["locality"] == "Hội An"
    assert client.get(f"{API}/listings/{hoi_an['id']}").json()["locality"] == "Hội An"
    assert len(client.get(f"{API}/listings", params={"category": "Beach"}).json()) == 4
    vn = client.get(f"{API}/listings", params={"location": "Vietnam"}).json()
    assert len(vn) == 16
    # Lọc theo miền: Bắc 6, Trung 6, Nam 4 (đủ 16, không trùng nhau)
    regions = {r: {x["id"] for x in client.get(f"{API}/listings", params={"location": r}).json()}
               for r in ("North", "Central", "South")}
    assert [len(regions[r]) for r in ("North", "Central", "South")] == [6, 6, 4]
    assert regions["North"] | regions["Central"] | regions["South"] == {x["id"] for x in everything}
    assert any(x["location"].startswith("Ha Noi") for x in client.get(f"{API}/listings", params={"location": "North"}).json())
    assert len(client.get(f"{API}/listings", params={"category": "City"}).json()) == 3
    assert len(client.get(f"{API}/listings", params={"category": "Rural"}).json()) == 3
    assert any(x["name"] == "Nhà nghỉ đồi chè" for x in client.get(f"{API}/listings", params={"q": "da lat"}).json())
    assert client.get(f"{API}/listings", params={"q": "Đà Lạt"}).json()      # có dấu vẫn khớp địa điểm
    prices = [x["price"] for x in client.get(f"{API}/listings", params={"sort": "price_asc"}).json()]
    assert prices == sorted(prices)
    assert all("Pool" in x["amenities"] for x in client.get(f"{API}/listings", params={"amenities": "Pool"}).json())


def test_listing_hidden_when_dates_taken(client, demo):
    assert book(client, demo, 5, 5, 7).status_code == 200
    ids = [x["id"] for x in client.get(f"{API}/listings", params={"checkIn": d(5), "checkOut": d(7)}).json()]
    assert 5 not in ids and len(ids) == 15


def test_demo_reviews_match_listing_ratings_after_restart(client):
    def review_ids():
        result = {}
        for listing in client.get(f"{API}/listings").json():
            reviews = client.get(f"{API}/listings/{listing['id']}/reviews").json()
            assert len(reviews) == 4
            avg = Decimal(sum(r["rating"] for r in reviews)) / len(reviews)
            assert Decimal(str(listing["rating"])) == round(avg, 1)
            result[listing["id"]] = [r["id"] for r in reviews]
        return result

    before = review_ids()
    assert len(before) == 16
    init_db()
    assert review_ids() == before


# ---------- Đặt phòng ----------
def test_booking_basic_and_price_server_side(client, demo):
    r = book(client, demo, 2, 5, 8)
    assert r.status_code == 200
    b = r.json()
    assert b["total"] == rules.total(18, 3) and b["status"] == "PAID" and len(b["refCode"]) == 14
    # client không gửi được tổng tiền / trạng thái: trường lạ bị bỏ qua
    r2 = client.post(f"{API}/bookings", headers=demo, json=paid({
        "listingId": 3, "checkIn": d(20), "checkOut": d(21), "guests": 1, "total": 0, "status": "COMPLETED"},
        expectedTotal=rules.total(45, 1)))
    assert r2.json()["total"] == rules.total(45, 1) and r2.json()["status"] == "PAID"


def test_double_booking_rejected(client, demo, eli):
    assert book(client, demo, 2, 5, 8).status_code == 200
    assert book(client, eli, 2, 7, 9).status_code == 409           # chồng ngày
    assert book(client, eli, 2, 8, 10).status_code == 200          # sát ngày trả phòng thì được


def test_same_user_can_book_several_listings_same_dates(client, demo):
    assert book(client, demo, 2, 5, 8).status_code == 200
    assert book(client, demo, 3, 6, 9).status_code == 200            # chỗ khác, cùng ngày: được
    assert book(client, demo, 2, 6, 9).status_code == 409            # cùng chỗ chồng ngày: vẫn bị chặn


def test_booking_validation(client, demo, john, admin):
    assert book(client, demo, 2, -2, 1).status_code == 400          # quá khứ
    assert book(client, demo, 2, 5, 5).status_code == 400           # 0 đêm
    assert book(client, demo, 2, 5, 36).status_code == 400          # > 30 đêm
    assert book(client, demo, 2, 400, 402).status_code == 400       # > 365 ngày tới
    assert book(client, demo, 2, 5, 7, guests=0).status_code == 400
    assert book(client, demo, 2, 5, 7, guests=4).status_code == 400 # vượt sức chứa (3)
    assert book(client, john, 2, 5, 7).status_code == 403           # chủ nhà đặt chỗ của mình
    assert book(client, admin, 2, 5, 7).status_code == 403          # admin không đặt
    assert book(client, demo, 999, 5, 7).status_code == 404


def test_hidden_listing_not_bookable(client, demo):
    with engine.begin() as connection:
        connection.execute(text("UPDATE listings SET hidden=true WHERE id=2"))
    assert book(client, demo, 2, 5, 7).status_code == 409
    assert 2 not in [x["id"] for x in client.get(f"{API}/listings").json()]


def test_cancel_refund_policy(client, demo):
    ids = {}
    for key, (a, b) in {"far": (50, 52), "mid": (2, 4), "near": (0, 2)}.items():
        ids[key] = book(client, demo, 2 + len(ids), a, b).json()["id"]
    assert client.post(f"{API}/bookings/{ids['far']}/cancel", headers=demo).json()["refund"] == rules.total(18, 2)
    assert client.post(f"{API}/bookings/{ids['mid']}/cancel", headers=demo).json()["refund"] == rules.total(45, 2) / 2
    assert client.post(f"{API}/bookings/{ids['near']}/cancel", headers=demo).json()["refund"] == 0
    assert client.post(f"{API}/bookings/{ids['far']}/cancel", headers=demo).status_code == 409   # huỷ lần 2


def test_cancel_only_owner(client, demo, eli):
    bid = book(client, demo, 2, 50, 52).json()["id"]
    assert client.post(f"{API}/bookings/{bid}/cancel", headers=eli).status_code == 409
    assert client.post(f"{API}/bookings/{bid}/cancel", headers=demo).status_code == 200


def test_cancelled_dates_free_again(client, demo, eli):
    bid = book(client, demo, 2, 50, 52).json()["id"]
    client.post(f"{API}/bookings/{bid}/cancel", headers=demo)
    assert book(client, eli, 2, 50, 52).status_code == 200


def test_db_exclusion_constraint(client, demo):
    """Chốt chặn cuối ở PostgreSQL: chèn thẳng đơn trùng ngày phải lỗi."""
    import pytest
    from sqlalchemy.exc import IntegrityError
    book(client, demo, 2, 5, 8)
    with pytest.raises(IntegrityError):
        with engine.begin() as c:
            c.execute(text("INSERT INTO bookings (user_id, listing_id, check_in, check_out, guests, total, status,"
                           " ref_code, created_at, refund) VALUES (4, 2, :a, :b, 1, 1, 'PAID', 'x', now(), 0)"),
                      {"a": d(6), "b": d(9)})


def test_past_booking_auto_completed(client, demo):
    mine = client.get(f"{API}/bookings/me", headers=demo).json()
    assert {b["status"] for b in mine} == {"COMPLETED", "PAID", "CANCELLED"}
    with engine.begin() as c:
        c.execute(text("UPDATE bookings SET check_in=:a, check_out=:b WHERE ref_code='00000072697002'"),
                  {"a": d(-5), "b": d(-3)})
    st = {b["refCode"]: b["status"] for b in client.get(f"{API}/bookings/me", headers=demo).json()}
    assert st["00000072697002"] == "COMPLETED"


# ---------- Đánh giá ----------
def test_review_rules(client, demo, eli):
    # Demo đã ở Nhà nghỉ đồi chè (COMPLETED).
    url = f"{API}/listings/3"
    st = client.get(f"{url}/review-state", headers=demo).json()
    assert st["canReview"] is True
    assert client.post(f"{url}/reviews", headers=demo, json={"rating": 0, "content": "x"}).status_code == 400
    assert client.post(f"{url}/reviews", headers=demo, json={"rating": 4, "content": "  "}).status_code == 400
    assert client.post(f"{url}/reviews", headers=demo, json={"rating": 4, "content": "Tốt"}).status_code == 200
    assert client.post(f"{url}/reviews", headers=demo, json={"rating": 4, "content": "Lại"}).status_code == 409
    # người chưa ở thì không đánh giá được
    assert client.post(f"{API}/listings/9/reviews", headers=eli, json={"rating": 5, "content": "x"}).status_code == 403
    # Điểm sao tính lại từ bốn đánh giá mẫu và đánh giá của khách.
    assert client.get(url).json()["rating"] == 4.6
    reviews = client.get(f"{url}/reviews").json()
    assert len(reviews) == 5 and reviews[0]["content"] == "Tốt"


# ---------- Yêu thích ----------
def test_favorites(client, demo):
    assert client.post(f"{API}/favorites/9/toggle", headers=demo).json()["favorite"] is True
    assert client.get(f"{API}/favorites/9", headers=demo).json()["favorite"] is True
    assert [x["id"] for x in client.get(f"{API}/favorites", headers=demo).json()] == [9]
    assert client.post(f"{API}/favorites/9/toggle", headers=demo).json()["favorite"] is False
    # chỗ ở nước ngoài đã thích từ trước thì không hiện nữa
    assert client.post(f"{API}/favorites/3/toggle", headers=demo).status_code == 200
    with engine.begin() as connection:
        connection.execute(text("UPDATE listings SET location='Omaha, USA' WHERE id=3"))
    assert client.get(f"{API}/favorites", headers=demo).json() == []
    assert client.get(f"{API}/listings/3").status_code == 404
    assert client.get(f"{API}/listings/3/reviews").status_code == 404
    assert book(client, demo, 3, 20, 22).status_code == 409
    assert any(row["listingId"] == 3 for row in client.get(f"{API}/bookings/me", headers=demo).json())


# ---------- Lịch bận (dữ liệu cũ của chủ nhà vẫn chặn khách đặt) ----------


def test_blocked_dates_stop_guest_booking(client, demo):
    # Không còn giao diện chủ nhà để chặn lịch, nhưng dữ liệu cũ vẫn phải chặn khách đặt
    with engine.begin() as connection:
        connection.execute(text("INSERT INTO blocked_dates (listing_id, date_from, date_to) VALUES (2, :a, :b)"),
                           {"a": d(5), "b": d(8)})
    assert book(client, demo, 2, 6, 7).status_code == 409                    # khách không đặt vào ngày bận
    assert book(client, demo, 2, 20, 22).status_code == 200                  # ngày khác vẫn đặt được


def test_profile_update(client, demo):
    assert client.put(f"{API}/auth/me", headers=demo, json={"name": "A"}).status_code == 400
    assert client.put(f"{API}/auth/me", headers=demo, json={"name": "Tên mới"}).json()["name"] == "Tên mới"


def test_shared_guest_capacity_allows_children(client, demo):
    url = f"{API}/listings/2"
    listing = client.get(url).json()
    assert listing["sharedGuestCapacity"] is True
    assert (listing["guestsMax"], listing["maxAdults"], listing["maxChildren"]) == (3, 3, 2)
    results = client.get(f"{API}/listings", params={"guests": 3, "children": 2}).json()
    assert listing["id"] in {row["id"] for row in results}
    body = {"listingId": listing["id"], "checkIn": d(40), "checkOut": d(42), "guests": 3}
    assert client.post(f"{API}/bookings", headers=demo, json=paid(body, children=3)).status_code == 400
    assert client.post(f"{API}/bookings", headers=demo, json=paid(body, children=2)).status_code == 200


