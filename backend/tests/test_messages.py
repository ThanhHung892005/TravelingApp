"""Nhắn tin khách - chủ nhà và đánh giá."""
from sqlalchemy import select

from app import models as m
from app.db import SessionLocal
from app.rules import add_days

API = "/api/v1"


def send(client, h, listing, guest, text, mid):
    return client.post(f"{API}/messages/{listing}/{guest}", json={"messageId": mid, "text": text}, headers=h)


def unread(client, h):
    return client.get(f"{API}/messages/unread-count", headers=h).json()["count"]


def test_guest_and_host_talk(client, demo, john):
    assert send(client, demo, 2, 0, "Còn phòng không?", "g1").status_code == 200
    send(client, demo, 2, 0, "Còn phòng không?", "g1")                     # gửi lại: không nhân đôi
    assert unread(client, john) == 1 and unread(client, demo) == 0
    [t] = client.get(f"{API}/messages/threads", headers=john).json()
    assert t["asHost"] and t["unread"] == 1 and t["preview"] == "Còn phòng không?"
    gid = t["guestId"]
    rows = client.get(f"{API}/messages/2/{gid}", headers=john).json()
    assert [r["mine"] for r in rows] == [False] and unread(client, john) == 0
    assert send(client, john, 2, gid, "Còn nhé", "h1").status_code == 200
    assert unread(client, demo) == 1
    rows = client.get(f"{API}/messages/2/0", headers=demo).json()          # mới nhất trước
    assert [(r["text"], r["mine"]) for r in rows] == [("Còn nhé", False), ("Còn phòng không?", True)]
    assert unread(client, demo) == 0


def test_message_permissions(client, demo, john, eli, admin):
    send(client, demo, 2, 0, "riêng tư", "g1")
    gid = client.get(f"{API}/messages/threads", headers=john).json()[0]["guestId"]
    # người thứ ba không đọc / gửi được vào cuộc trò chuyện của người khác
    assert client.get(f"{API}/messages/2/{gid}", headers=eli).status_code == 404
    assert send(client, eli, 2, gid, "chen vào", "e1").status_code == 404
    assert client.get(f"{API}/messages/threads", headers=eli).json() == []
    assert send(client, admin, 2, 0, "a", "a1").status_code == 403
    assert send(client, john, 2, 0, "tự nhắn", "h0").status_code == 404     # chỗ ở của mình
    assert send(client, john, 3, gid, "chào mời", "h1").status_code == 404  # khách chưa hỏi, chưa đặt
    assert send(client, demo, 2, 0, "   ", "g2").status_code == 400


def test_review_after_stay_reaches_host(client, demo, john):
    done = [b for b in client.get(f"{API}/bookings/me", headers=demo).json() if b["status"] == "COMPLETED"][0]
    lid = done["listingId"]
    assert client.get(f"{API}/messages/{lid}/0/info", headers=demo).json()["listingId"] == lid
    state = client.get(f"{API}/listings/{lid}/review-state", headers=demo).json()
    body = {"rating": 5, "content": "Chủ nhà trả lời nhanh"}
    if state["canReview"]:
        assert client.post(f"{API}/listings/{lid}/reviews", json=body, headers=demo).status_code == 200
        assert any(r["content"] == body["content"]
                   for r in client.get(f"{API}/host/reviews", headers=john).json())
    # đánh giá lần hai bị chặn
    assert client.post(f"{API}/listings/{lid}/reviews", json=body, headers=demo).status_code >= 400


def test_new_review_notifies_host_once(client, demo, john):
    # tạo một đơn đã ở xong ở chỗ chưa đánh giá bằng cách sửa ngày trực tiếp trong CSDL
    with SessionLocal() as db:
        demo_id = db.scalar(select(m.User.id).where(m.User.email == "demo@gmail.com"))
        db.add(m.Booking(user_id=demo_id, listing_id=5, check_in=add_days(-10), check_out=add_days(-8),
                         guests=1, total=100, status="COMPLETED", ref_code="TEST-REVIEW"))
        db.commit()
    assert client.get(f"{API}/messages/5/0/info", headers=demo).json()["canReview"]
    body = {"rating": 4, "content": "Ổn"}
    assert client.post(f"{API}/listings/5/reviews", json=body, headers=demo).status_code == 200
    assert not client.get(f"{API}/messages/5/0/info", headers=demo).json()["canReview"]
    titles = [n["title"] for n in client.get(f"{API}/notifications", headers=john).json()]
    assert titles.count("Có đánh giá mới") == 1
    assert any(r["content"] == "Ổn" for r in client.get(f"{API}/host/reviews", headers=john).json())
