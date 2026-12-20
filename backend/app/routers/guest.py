"""Chỗ ở, yêu thích, đặt phòng, đánh giá, thông báo (phía khách)."""
from datetime import date

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel
from sqlalchemy import exists, func, select, update
from sqlalchemy.orm import Session

from .. import cache
from .. import models as m
from .. import rules, services
from ..agent.preferences import invalidate_user_preferences
from ..db import get_db
from ..deps import booking_json, current_user, fail, fmt_dt, listing_json, review_json
from ..deps import require_role

router = APIRouter(tags=["guest"])


def _date(s: str, what="ngày") -> date:
    try:
        return date.fromisoformat(s)
    except ValueError:
        fail(400, f"{what} không đúng định dạng yyyy-MM-dd")


# ---------- Chỗ ở (công khai) ----------
@router.get("/listings")
def listings(category: str = "", location: str = "", maxPrice: int = 0, type: str = "",
             amenities: str = "", guests: int = 0, checkIn: str = "", checkOut: str = "",
             sort: str = "rating_desc", q: str = "", children: int = 0, db: Session = Depends(get_db)):
    ci = _date(checkIn) if checkIn else None
    co = _date(checkOut) if checkOut else None
    rows = services.search_listings(db, category, location, maxPrice, type, amenities, guests, ci, co, sort, q, children)
    return [listing_json(l) for l in rows]


@router.get("/listings/{listing_id}")
def listing_detail(listing_id: int, db: Session = Depends(get_db)):
    cache_key = f"cache:listing:{listing_id}"
    cached = cache.cache_get_json(cache_key)
    if cached is not None:
        return cached
    l = services.get_domestic_listing(db, listing_id)
    data = listing_json(l)
    data["bookable"] = services.is_bookable(db, l)
    host = db.get(m.User, l.host_id) if l.host_id else None
    data["hostName"] = host.name if host else ""
    cache.cache_set_json(cache_key, data, 300)
    return data


@router.get("/listings/{listing_id}/reviews")
def listing_reviews(listing_id: int, db: Session = Depends(get_db)):
    cache_key = f"cache:reviews:{listing_id}"
    cached = cache.cache_get_json(cache_key)
    if cached is not None:
        return cached
    services.get_domestic_listing(db, listing_id)
    rows = db.execute(select(m.Review, m.User.name).join(m.User, m.User.id == m.Review.user_id)
                      .where(m.Review.listing_id == listing_id)
                      .order_by(m.Review.created_at.desc(), m.Review.id.desc())).all()
    data = [review_json(r, name) for r, name in rows]
    cache.cache_set_json(cache_key, data, 300)
    return data


@router.get("/listings/{listing_id}/availability")
def availability(listing_id: int, checkIn: str, checkOut: str, db: Session = Depends(get_db)):
    services.get_domestic_listing(db, listing_id)
    ci, co = _date(checkIn), _date(checkOut)
    free = not services.has_booking(db, listing_id, ci, co) and not services.is_blocked(db, listing_id, ci, co)
    return {"available": free}


# ---------- Yêu thích ----------
@router.get("/favorites")
def favorites(u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    q = (select(m.Listing).join(m.Favorite, m.Favorite.listing_id == m.Listing.id)
         .where(m.Favorite.user_id == u.id, m.Listing.hidden.is_(False), services.host_active(),
                services.domestic_listing())
         .order_by(m.Favorite.created_at.desc(), m.Listing.id.desc()))
    return [listing_json(l) for l in db.scalars(q)]


@router.get("/favorites/{listing_id}")
def is_favorite(listing_id: int, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    services.get_domestic_listing(db, listing_id)
    return {"favorite": bool(db.get(m.Favorite, (u.id, listing_id)))}


@router.post("/favorites/{listing_id}/toggle")
def toggle_favorite(listing_id: int, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    services.get_domestic_listing(db, listing_id)
    f = db.get(m.Favorite, (u.id, listing_id))
    if f:
        db.delete(f)
    else:
        db.add(m.Favorite(user_id=u.id, listing_id=listing_id))
    db.commit()
    invalidate_user_preferences(u.id)
    return {"favorite": f is None}


# ---------- Đặt phòng ----------
class BookingIn(BaseModel):
    listingId: int
    checkIn: str
    checkOut: str
    guests: int                          # tổng khách, gồm cả trẻ em
    children: int = 0
    paymentMethod: str                   # mã phương thức thanh toán demo
    requestKey: str | None = None        # chống bấm đặt hai lần
    expectedTotal: float                 # giá app đã hiện; lệch với server -> 409
    policyVersion: str
    policyReviewed: bool = False


@router.post("/bookings")
def create_booking(body: BookingIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    b = services.create_booking(db, u, body.listingId, _date(body.checkIn), _date(body.checkOut), body.guests,
                                body.paymentMethod, body.expectedTotal, body.policyVersion,
                                body.policyReviewed, body.requestKey, body.children)
    l = db.get(m.Listing, b.listing_id)
    return booking_json(b, l.name, image=l.image)


class HoldIn(BaseModel):
    listingId: int
    checkIn: str
    checkOut: str


@router.post("/holds")
def create_hold(body: HoldIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    return {"seconds": services.hold_dates(db, u, body.listingId, _date(body.checkIn), _date(body.checkOut))}


@router.delete("/holds")
def delete_hold(u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    services.release_hold(db, u)
    return {"ok": True}


@router.get("/bookings/me")
def my_bookings(status: str = "", offset: int = 0, limit: int = 0, u: m.User = Depends(current_user),
                db: Session = Depends(get_db)):
    """status rỗng = tất cả. PAID xếp ngày nhận gần nhất lên trước, còn lại mới nhất trước. limit 0 = không phân trang."""
    services.complete_past(db)
    q = (select(m.Booking, m.Listing.name, m.Listing.image).join(m.Listing, m.Listing.id == m.Booking.listing_id)
         .where(m.Booking.user_id == u.id))
    q = q.order_by(m.Booking.check_in.asc(), m.Booking.id.asc()) if status == "PAID" \
        else q.order_by(m.Booking.check_in.desc(), m.Booking.id.desc())
    if status:
        q = q.where(m.Booking.status == status)
    if limit > 0:
        q = q.offset(max(offset, 0)).limit(min(limit, 100))
    return [booking_json(b, name, image=img) for b, name, img in db.execute(q).all()]


@router.get("/bookings/{booking_id}")
def one_booking(booking_id: int, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    services.complete_past(db)
    row = db.execute(select(m.Booking, m.Listing.name, m.Listing.image)
                     .join(m.Listing, m.Listing.id == m.Booking.listing_id)
                     .where(m.Booking.id == booking_id, m.Booking.user_id == u.id)).first()
    if row is None:
        fail(404, "Không tìm thấy đơn đặt")
    b, name, img = row
    data = booking_json(b, name, image=img)
    q = services.cancel_quote(b)
    data["cancelRefund"] = q          # None nếu không huỷ được; app dùng để hiện ước tính
    return data


class CancelIn(BaseModel):
    expectedRefund: float | None = None
    reason: str = ""


@router.post("/bookings/{booking_id}/cancel")
def cancel(booking_id: int, body: CancelIn | None = None, u: m.User = Depends(current_user),
           db: Session = Depends(get_db)):
    body = body or CancelIn()
    return {"refund": services.cancel_booking(db, u, booking_id, body.expectedRefund, body.reason)}


# ---------- Đánh giá ----------
class ReviewIn(BaseModel):
    rating: int
    content: str


@router.get("/listings/{listing_id}/review-state")
def review_state(listing_id: int, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    services.get_domestic_listing(db, listing_id)
    services.complete_past(db)
    done = db.scalar(select(exists().where(m.Booking.user_id == u.id, m.Booking.listing_id == listing_id,
                                           m.Booking.status == "COMPLETED")))
    reviewed = db.scalar(select(exists().where(m.Review.user_id == u.id, m.Review.listing_id == listing_id)))
    return {"canReview": bool(done and not reviewed), "hasCompleted": bool(done), "hasReviewed": bool(reviewed)}


@router.post("/listings/{listing_id}/reviews")
def add_review(listing_id: int, body: ReviewIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    r = services.create_review(db, u, listing_id, body.rating, body.content)
    return review_json(r, u.name)


# ---------- Thông báo ----------
@router.get("/notifications")
def notifications(u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    rows = db.scalars(select(m.Notification).where(m.Notification.user_id == u.id)
                      .order_by(m.Notification.created_at.desc(), m.Notification.id.desc()))
    return [{"id": n.id, "bookingId": n.booking_id or 0, "title": n.title, "content": n.content,
             "createdAt": fmt_dt(n.created_at), "unread": n.read_at is None, "eventKey": n.event_key or ""}
            for n in rows]


@router.get("/notifications/unread-count")
def unread_count(u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    cache_key = f"cache:unread:{u.id}"
    cached = cache.cache_get_json(cache_key)
    if cached is not None:
        return cached
    n = db.scalar(select(func.count()).select_from(m.Notification)
                  .where(m.Notification.user_id == u.id, m.Notification.read_at.is_(None)))
    res = {"count": n}
    cache.cache_set_json(cache_key, res, 60)
    return res


class ReadIn(BaseModel):
    id: int = 0               # 0 = đánh dấu tất cả
    bookingId: int = 0
    event: str = ""           # confirmed | cancelled (kèm bookingId)


@router.post("/notifications/read")
def mark_read(body: ReadIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    q = update(m.Notification).where(m.Notification.user_id == u.id, m.Notification.read_at.is_(None))
    if body.id > 0:
        q = q.where(m.Notification.id == body.id)
    elif body.bookingId > 0:
        if body.event not in ("confirmed", "cancelled"):
            return {"ok": True}
        q = q.where(m.Notification.booking_id == body.bookingId,
                    m.Notification.event_key == f"{body.event}:{body.bookingId}")
    db.execute(q.values(read_at=m.now()))
    db.commit()
    cache.cache_delete(f"cache:unread:{u.id}")
    return {"ok": True}


@router.get("/images/{image_id}")
def listing_image(image_id: int, db: Session = Depends(get_db)):
    cache_key = f"cache:img:{image_id}"
    cached = cache.cache_get_json(cache_key)
    if cached is not None:
        return cached
    img = db.get(m.ListingImage, image_id)
    if img is None:
        fail(404, "Không có ảnh")
    res = {"data": img.data}
    cache.cache_set_json(cache_key, res, 86400)
    return res
