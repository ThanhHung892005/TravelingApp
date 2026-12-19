"""Tính năng thêm ở V2.1: thanh toán thẻ demo, chính sách huỷ, thông báo đã đọc, hồ sơ, chat."""
from app.config import settings
from datetime import datetime, timezone

from app import rules
from tests.conftest import paid
from app.rules import add_days

API = "/api/v1"


def book(client, h, listing=2, d_in=20, nights=2, **extra):
    body = {"listingId": listing, "checkIn": add_days(d_in).isoformat(),
            "checkOut": add_days(d_in + nights).isoformat(), "guests": 2}
    return client.post(f"{API}/bookings", json=paid(body, **extra), headers=h)


def test_card_declined_and_expired(client, eli):
    assert book(client, eli, paymentMethod="declined-demo").status_code == 402
    assert book(client, eli, paymentMethod="expired-demo").status_code == 400
    assert book(client, eli, paymentMethod="nope").status_code == 400
    # không có đơn nào bị tạo khi thanh toán lỗi
    assert client.get(f"{API}/bookings/me", headers=eli).json() == []


def test_card_ok_and_snapshot(client, eli):
    r = book(client, eli, paymentMethod="visa-demo", expectedTotal=44.0, policyVersion="local-demo-v1")
    assert r.status_code == 200, r.text
    b = r.json()
    assert b["paymentMethod"] == "Visa •••• 4242 (demo)" and b["nightlyRate"] == 20 and b["serviceFee"] == 4


def test_price_or_policy_changed(client, eli):
    assert book(client, eli, expectedTotal=1.0).status_code == 409
    assert book(client, eli, policyVersion="khac").status_code == 409


def test_request_key_is_idempotent(client, eli):
    a = book(client, eli, requestKey="k1").json()
    b = book(client, eli, requestKey="k1").json()
    assert a["id"] == b["id"]
    assert len(client.get(f"{API}/bookings/me", headers=eli).json()) == 1


def test_cancel_expected_refund_must_match(client, eli):
    bid = book(client, eli, d_in=20).json()["id"]
    one = client.get(f"{API}/bookings/{bid}", headers=eli).json()
    assert one["cancelRefund"] == 44.0
    assert client.post(f"{API}/bookings/{bid}/cancel", json={"expectedRefund": 10}, headers=eli).status_code == 409
    r = client.post(f"{API}/bookings/{bid}/cancel", json={"expectedRefund": 44, "reason": "đổi kế hoạch"}, headers=eli)
    assert r.status_code == 200 and r.json()["refund"] == 44.0


def test_policy_refund_rules():
    d = add_days(10)
    at = lambda days, h=12: datetime.combine(add_days(days), datetime.min.time(), tzinfo=rules.policy_zone(None)).replace(hour=h)
    assert rules.policy_refund(100, d, rules.POLICY_DEFAULT, None, at(5)) == 100          # 5 ngày trước
    assert rules.policy_refund(100, d, rules.POLICY_DEFAULT, None, at(8, 12)) == 50        # 2 ngày trước
    assert rules.policy_refund(100, d, rules.POLICY_DEFAULT, None, at(10, 8)) == 0         # đúng ngày nhận
    assert rules.policy_refund(100, d, rules.POLICY_BALI, "Asia/Makassar", at(2)) == 100   # >7 ngày
    assert rules.policy_refund(100, d, rules.POLICY_BALI, "Asia/Makassar", at(5)) == 50    # 5 ngày trước


def test_notifications_read_flow(client, eli):
    bid = book(client, eli, requestKey="n1").json()["id"]
    feed = client.get(f"{API}/notifications", headers=eli).json()
    first = next(n for n in feed if n["bookingId"] == bid)
    assert first["unread"] and first["eventKey"] == f"confirmed:{bid}"
    assert client.get(f"{API}/notifications/unread-count", headers=eli).json()["count"] >= 1
    client.post(f"{API}/notifications/read", json={"bookingId": bid, "event": "confirmed"}, headers=eli)
    feed = client.get(f"{API}/notifications", headers=eli).json()
    assert not next(n for n in feed if n["bookingId"] == bid)["unread"]
    client.post(f"{API}/notifications/read", json={}, headers=eli)       # đọc tất cả
    assert client.get(f"{API}/notifications/unread-count", headers=eli).json()["count"] == 0


def test_bookings_paging_and_other_user_cannot_read(client, demo, eli):
    page = client.get(f"{API}/bookings/me?offset=0&limit=2", headers=demo).json()
    assert len(page) == 2
    bid = page[0]["id"]
    assert client.get(f"{API}/bookings/{bid}", headers=eli).status_code == 404


def test_profile_edit(client, eli):
    r = client.put(f"{API}/auth/me/profile", json={"name": "  Eli   Lopez ", "contactEmail": "e@x.com",
                                                   "avatar": "QUJD"}, headers=eli)
    assert r.status_code == 200
    me = r.json()
    assert me["name"] == "Eli Lopez" and me["contactEmail"] == "e@x.com" and me["hasAvatar"]
    assert client.get(f"{API}/auth/me/avatar", headers=eli).json()["avatar"] == "QUJD"
    assert client.put(f"{API}/auth/me/profile", json={"contactEmail": "sai"}, headers=eli).status_code == 400
    assert client.put(f"{API}/auth/me/profile", json={"name": "a"}, headers=eli).status_code == 400


def test_phone_login_removed(client):
    assert client.post(f"{API}/auth/phone", json={"number": "+12025550101"}).status_code in (404, 405)


def test_profile_phone(client, eli):
    r = client.put(f"{API}/auth/me/profile", json={"phone": "0912345678"}, headers=eli)
    assert r.status_code == 200 and r.json()["phone"] == "0912345678"
    assert client.put(f"{API}/auth/me/profile", json={"phone": "123"}, headers=eli).status_code == 400
    assert client.put(f"{API}/auth/me/profile", json={"phone": ""}, headers=eli).json()["phone"] == ""


def test_new_account_must_complete_profile(client):
    code = client.post(f"{API}/auth/otp/send", json={"email": "moi@gmail.com", "purpose": "REGISTER"}).json()["devOtp"]
    r = client.post(f"{API}/auth/register", json={"email": "moi@gmail.com", "name": "Moi",
                                                  "password": "abcd", "otp": code}).json()
    assert r["user"]["needsProfile"]
    h = {"Authorization": "Bearer " + r["token"]}
    half = client.put(f"{API}/auth/me/profile", json={"phone": "0912345678"}, headers=h)
    assert half.json()["needsProfile"]
    full = client.put(f"{API}/auth/me/profile", json={"contactEmail": "moi@gmail.com"}, headers=h)
    assert not full.json()["needsProfile"]


def test_google_needs_valid_token(client):
    # chỉ gửi email (như chế độ dev cũ) thì không được cấp token
    r = client.post(f"{API}/auth/google", json={"email": "admin@gmail.com", "idToken": "gia"})
    assert r.status_code == 401


def test_otp_not_echoed_and_rate_limited(client, monkeypatch):
    monkeypatch.setattr(settings, "otp_dev_echo", False)
    body = {"email": "demo@gmail.com", "purpose": "RESET"}
    r = client.post(f"{API}/auth/otp/send", json=body)
    assert r.status_code == 200 and "devOtp" not in r.json()
    assert client.post(f"{API}/auth/otp/send", json=body).status_code == 429


def test_chat_threads(client, demo, eli):
    assert client.post(f"{API}/chat/0", json={"messageId": "a", "text": "xin chào"}, headers=demo).status_code == 200
    client.post(f"{API}/chat/0", json={"messageId": "a", "text": "xin chào"}, headers=demo)    # gửi lại: không nhân đôi
    rows = client.get(f"{API}/chat/0", headers=demo).json()          # tin mới nhất trước
    assert [r["fromSupport"] for r in rows] == [True, False]
    bid = client.get(f"{API}/bookings/me", headers=demo).json()[0]["id"]
    assert client.post(f"{API}/chat/{bid}", json={"messageId": "b", "text": "hỏi đơn"}, headers=demo).status_code == 200
    t = client.get(f"{API}/chat/threads", headers=demo).json()
    assert t["hasGeneral"] and {x["bookingId"] for x in t["threads"]} == {0, bid}
    assert client.post(f"{API}/chat/{bid}", json={"messageId": "c", "text": "x"}, headers=eli).status_code == 404
    assert client.get(f"{API}/chat/threads", headers=eli).json()["threads"] == []


def test_chat_auto_reply_by_keyword(client, demo):
    client.post(f"{API}/chat/0", json={"messageId": "k", "text": "Tôi muốn HUỶ đơn"}, headers=demo)
    assert "Huỷ đặt chỗ" in client.get(f"{API}/chat/0", headers=demo).json()[0]["text"]


def test_payment_is_required(client, eli):
    body = {"listingId": 2, "checkIn": add_days(20).isoformat(), "checkOut": add_days(22).isoformat(), "guests": 2}
    assert client.post(f"{API}/bookings", json=body, headers=eli).status_code == 422
    assert client.post(f"{API}/bookings", json=paid(body, policyReviewed=False), headers=eli).status_code == 400
    assert client.get(f"{API}/bookings/me", headers=eli).json() == []


def test_request_key_must_match_same_stay(client, eli):
    a = book(client, eli, requestKey="k2")
    assert book(client, eli, listing=3, requestKey="k2").status_code == 409
    client.post(f"{API}/bookings/{a.json()['id']}/cancel", headers=eli)
    assert book(client, eli, requestKey="k2").status_code == 409


def test_hold_blocks_other_users(client, eli, demo):
    body = {"listingId": 2, "checkIn": add_days(20).isoformat(), "checkOut": add_days(22).isoformat()}
    first = client.post(f"{API}/holds", json=body, headers=eli).json()["seconds"]
    assert 590 <= first <= 600
    assert client.post(f"{API}/holds", json=body, headers=eli).json()["seconds"] <= first
    assert client.post(f"{API}/holds", json=body, headers=demo).status_code == 409
    assert book(client, demo).status_code == 409
    client.delete(f"{API}/holds", headers=eli)
    assert book(client, demo).status_code == 200
    assert client.post(f"{API}/holds", json=body, headers=demo).status_code == 200   # gửi lại sau mất mạng


def test_qr_transfer_demo(client, eli):
    r = book(client, eli, paymentMethod="qr-demo")
    assert r.status_code == 200 and r.json()["paymentMethod"] == "Chuyển khoản QR (demo)"


def test_hold_rejects_own_overlapping_trip(client, eli):
    assert book(client, eli, listing=2).status_code == 200
    body = {"listingId": 3, "checkIn": add_days(21).isoformat(), "checkOut": add_days(23).isoformat()}
    r = client.post(f"{API}/holds", json=body, headers=eli)
    assert r.status_code == 409 and "trùng ngày" in r.json()["detail"]


def test_search_text_ignores_accents():
    from app import rules
    villa = ("Biệt thự ven biển", "Phuket, Thailand, Asia")
    dalat = ("Nhà nghỉ đồi chè", "Da Lat, Vietnam, Asia")
    assert rules.text_matches("biet thu", *villa)
    assert rules.text_matches("Thái Lan", *villa)
    for q in ("Đà Lạt", "dalat", "Việt Nam", "vietnam", "doi che"):
        assert rules.text_matches(q, *dalat), q
    for q in ("zzz", "%", "iet"):
        assert not rules.text_matches(q, *dalat), q


def test_favorites_newest_first(client, eli):
    for listing in (10, 9, 5):
        client.post(f"{API}/favorites/{listing}/toggle", headers=eli)
    ids = [l["id"] for l in client.get(f"{API}/favorites", headers=eli).json()]
    assert ids[:3] == [5, 9, 10]
