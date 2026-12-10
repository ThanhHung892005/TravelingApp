"""Nhắn tin giữa khách và chủ nhà. Mỗi cuộc trò chuyện = (chỗ ở, khách)."""
from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlalchemy import func, or_, select, update
from sqlalchemy.orm import Session

from .. import models as m
from .. import services
from ..db import get_db
from ..deps import current_user, fail, fmt_dt

router = APIRouter(prefix="/messages", tags=["messages"])


def _mine(u: m.User):
    """Các tin thuộc cuộc trò chuyện của tôi: tôi là khách, hoặc chỗ ở là của tôi."""
    return or_(m.HostMessage.guest_id == u.id,
               m.HostMessage.listing_id.in_(select(m.Listing.id).where(m.Listing.host_id == u.id)))


def _open(db: Session, u: m.User, listing_id: int, guest_id: int):
    """Kiểm tra quyền. Trả về (chỗ ở, id khách, người bên kia). guest_id = 0 nghĩa là chính tôi."""
    if u.role == "ADMIN":
        fail(403, "Admin không dùng tin nhắn")
    l = db.get(m.Listing, listing_id)
    if l is None or not l.host_id:
        fail(404, "Không có cuộc trò chuyện này")
    as_host = l.host_id == u.id
    gid = guest_id if as_host else u.id
    if (as_host and gid in (0, u.id)) or (not as_host and guest_id not in (0, u.id)):
        fail(404, "Không có cuộc trò chuyện này")
    started = db.scalar(select(m.HostMessage.id).where(
        m.HostMessage.listing_id == l.id, m.HostMessage.guest_id == gid).limit(1)) is not None
    booked = db.scalar(select(m.Booking.id).where(
        m.Booking.listing_id == l.id, m.Booking.user_id == gid).limit(1)) is not None
    # Chủ nhà không tự nhắn cho người lạ; khách mới chỉ nhắn được chỗ đang nhận đặt
    if not (started or booked or (not as_host and services.is_bookable(db, l))):
        fail(404, "Không có cuộc trò chuyện này")
    return l, gid, db.get(m.User, gid if as_host else l.host_id)


@router.get("/threads")
def threads(u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    last = select(func.max(m.HostMessage.id)).where(_mine(u)).group_by(m.HostMessage.listing_id,
                                                                       m.HostMessage.guest_id)
    out = []
    rows = db.execute(select(m.HostMessage, m.Listing).join(m.Listing, m.Listing.id == m.HostMessage.listing_id)
                      .where(m.HostMessage.id.in_(last)).order_by(m.HostMessage.id.desc())).all()
    for msg, l in rows:
        as_host = l.host_id == u.id
        other = db.get(m.User, msg.guest_id if as_host else l.host_id)
        unread = db.scalar(select(func.count()).select_from(m.HostMessage).where(
            m.HostMessage.listing_id == l.id, m.HostMessage.guest_id == msg.guest_id,
            m.HostMessage.sender_id != u.id, m.HostMessage.read_at.is_(None)))
        out.append({"listingId": l.id, "guestId": msg.guest_id, "listingName": l.name,
                    "otherName": other.name if other else "", "asHost": as_host,
                    "preview": msg.body[:90], "mine": msg.sender_id == u.id,
                    "time": fmt_dt(msg.created_at), "unread": unread})
    return out


@router.get("/unread-count")
def unread_count(u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    n = db.scalar(select(func.count()).select_from(m.HostMessage).where(
        _mine(u), m.HostMessage.sender_id != u.id, m.HostMessage.read_at.is_(None)))
    return {"count": n}


@router.get("/{listing_id}/{guest_id}/info")
def info(listing_id: int, guest_id: int, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    l, gid, other = _open(db, u, listing_id, guest_id)
    services.complete_past(db)
    stayed = db.scalar(select(m.Booking.id).where(
        m.Booking.listing_id == l.id, m.Booking.user_id == gid, m.Booking.status == "COMPLETED").limit(1))
    reviewed = db.scalar(select(m.Review.id).where(m.Review.listing_id == l.id, m.Review.user_id == gid).limit(1))
    return {"canReview": stayed is not None and reviewed is None,
            "listingId": l.id, "guestId": gid, "listingName": l.name, "otherName": other.name,
            "asHost": l.host_id == u.id, "canSend": not other.locked}


@router.get("/{listing_id}/{guest_id}")
def messages(listing_id: int, guest_id: int, before: int = 0, size: int = 21,
             u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    """Tin mới nhất trước; đọc xong thì đánh dấu tin của người kia là đã đọc."""
    l, gid, _ = _open(db, u, listing_id, guest_id)
    same = (m.HostMessage.listing_id == l.id, m.HostMessage.guest_id == gid)
    q = select(m.HostMessage).where(*same)
    if before > 0:
        q = q.where(m.HostMessage.id < before)
    rows = db.scalars(q.order_by(m.HostMessage.id.desc()).limit(max(1, min(size, 100)))).all()
    out = [{"id": r.id, "text": r.body, "time": fmt_dt(r.created_at), "mine": r.sender_id == u.id}
           for r in rows]
    db.execute(update(m.HostMessage).where(*same, m.HostMessage.sender_id != u.id,
                                           m.HostMessage.read_at.is_(None)).values(read_at=m.now()))
    db.commit()
    return out


class MessageIn(BaseModel):
    messageId: str
    text: str


@router.post("/{listing_id}/{guest_id}")
def send(listing_id: int, guest_id: int, body: MessageIn, u: m.User = Depends(current_user),
         db: Session = Depends(get_db)):
    l, gid, other = _open(db, u, listing_id, guest_id)
    text = body.text.strip()
    if not text or len(text) > 2000 or not body.messageId or len(body.messageId) > 60:
        fail(400, "Tin nhắn không hợp lệ")
    if other.locked:
        fail(409, "Tài khoản bên kia đang bị khoá")
    sent = db.scalar(select(m.HostMessage.id).where(m.HostMessage.sender_id == u.id,
                                                    m.HostMessage.message_id == body.messageId))
    if sent is None:                         # gửi lại cùng messageId thì coi như đã lưu
        db.add(m.HostMessage(listing_id=l.id, guest_id=gid, sender_id=u.id,
                             message_id=body.messageId, body=text))
        db.commit()
    return {"ok": True}
