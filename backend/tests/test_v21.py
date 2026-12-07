"""Tính năng thêm ở V2.1: thanh toán thẻ demo, chính sách huỷ, thông báo đã đọc, hồ sơ, chat, đăng nhập SĐT."""
from datetime import datetime, timezone

from app import rules
from app.rules import add_days

API = "/api/v1"


def book(client, h, listing=2, d_in=20, nights=2, **extra):
    body = {"listingId": listing, "checkIn": add_days(d_in).isoformat(),
            "checkOut": add_days(d_in + nights).isoformat(), "guests": 2, **extra}
    return client.post(f"{API}/bookings", json=body, headers=h)


def test_card_declined_and_expired(client, eli):
    assert book(client, eli, paymentMethod="declined-demo").status_code == 402
    assert book(client, eli, paymentMethod="expired-demo").status_code == 400
    assert book(client, eli, paymentMethod="nope").status_code == 400
    # không có đơn nào bị tạo khi thanh toán lỗi
    assert client.get(f"{API}/bookings/me", headers=eli).json() == []


def test_card_ok_and_snapshot(client, eli):
    r = book(client, eli, paymentMethod="visa-demo", expectedTotal=50.0, policyVersion="local-demo-v1")
    assert r.status_code == 200, r.text
    b = r.json()
    assert b["paymentMethod"] == "Visa •••• 4242 (demo)" and b["nightlyRate"] == 20 and b["serviceFee"] == 10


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
    assert one["cancelRefund"] == 50.0
    assert client.post(f"{API}/bookings/{bid}/cancel", json={"expectedRefund": 10}, headers=eli).status_code == 409
    r = client.post(f"{API}/bookings/{bid}/cancel", json={"expectedRefund": 50, "reason": "đổi kế hoạch"}, headers=eli)
    assert r.status_code == 200 and r.json()["refund"] == 50.0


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


def test_phone_login_demo_number_only(client):
    assert client.post(f"{API}/auth/phone", json={"number": "+12025550199"}).status_code == 400
    r = client.post(f"{API}/auth/phone", json={"number": "+12025550101"})
    assert r.status_code == 200 and r.json()["user"]["name"] == ""
    again = client.post(f"{API}/auth/phone", json={"number": "+12025550101"})
    assert again.json()["user"]["id"] == r.json()["user"]["id"]


def test_chat_threads(client, demo, eli):
    assert client.post(f"{API}/chat/0", json={"messageId": "a", "text": "xin chào"}, headers=demo).status_code == 200
    client.post(f"{API}/chat/0", json={"messageId": "a", "text": "xin chào"}, headers=demo)    # gửi lại: không nhân đôi
    assert len(client.get(f"{API}/chat/0", headers=demo).json()) == 1
    bid = client.get(f"{API}/bookings/me", headers=demo).json()[0]["id"]
    assert client.post(f"{API}/chat/{bid}", json={"messageId": "b", "text": "hỏi đơn"}, headers=demo).status_code == 200
    t = client.get(f"{API}/chat/threads", headers=demo).json()
    assert t["hasGeneral"] and {x["bookingId"] for x in t["threads"]} == {0, bid}
    assert client.post(f"{API}/chat/{bid}", json={"messageId": "c", "text": "x"}, headers=eli).status_code == 404
    assert client.get(f"{API}/chat/threads", headers=eli).json()["threads"] == []
