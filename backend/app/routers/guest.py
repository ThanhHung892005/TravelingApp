"""Chỗ ở, yêu thích, đặt phòng, đánh giá, thông báo (phía khách)."""
from datetime import date

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel
from sqlalchemy import exists, select
from sqlalchemy.orm import Session

from .. import models as m
from .. import rules, services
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
             sort: str = "rating_desc", q: str = "", db: Session = Depends(get_db)):
    ci = _date(checkIn) if checkIn else None
    co = _date(checkOut) if checkOut else None
    rows = services.search_listings(db, category, location, maxPrice, type, amenities, guests, ci, co, sort, q)
    return [listing_json(l) for l in rows]


@router.get("/listings/{listing_id}")
def listing_detail(listing_id: int, db: Session = Depends(get_db)):
    l = db.get(m.Listing, listing_id)
    if l is None:
        fail(404, "Không tìm thấy chỗ ở")
    data = listing_json(l)
    data["bookable"] = services.is_bookable(db, l)
    return data


@router.get("/listings/{listing_id}/reviews")
def listing_reviews(listing_id: int, db: Session = Depends(get_db)):
    rows = db.execute(select(m.Review, m.User.name).join(m.User, m.User.id == m.Review.user_id)
                      .where(m.Review.listing_id == listing_id).order_by(m.Review.id.desc())).all()
    return [review_json(r, name) for r, name in rows]


@router.get("/listings/{listing_id}/availability")
def availability(listing_id: int, checkIn: str, checkOut: str, db: Session = Depends(get_db)):
    ci, co = _date(checkIn), _date(checkOut)
    free = not services.has_booking(db, listing_id, ci, co) and not services.is_blocked(db, listing_id, ci, co)
    return {"available": free}


# ---------- Yêu thích ----------
@router.get("/favorites")
def favorites(u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    q = (select(m.Listing).join(m.Favorite, m.Favorite.listing_id == m.Listing.id)
         .where(m.Favorite.user_id == u.id, m.Listing.hidden.is_(False), services.host_active()))
    return [listing_json(l) for l in db.scalars(q)]


@router.get("/favorites/{listing_id}")
def is_favorite(listing_id: int, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    return {"favorite": bool(db.get(m.Favorite, (u.id, listing_id)))}


@router.post("/favorites/{listing_id}/toggle")
def toggle_favorite(listing_id: int, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    if db.get(m.Listing, listing_id) is None:
        fail(404, "Không tìm thấy chỗ ở")
    f = db.get(m.Favorite, (u.id, listing_id))
    if f:
        db.delete(f)
    else:
        db.add(m.Favorite(user_id=u.id, listing_id=listing_id))
    db.commit()
    return {"favorite": f is None}


# ---------- Đặt phòng ----------
class BookingIn(BaseModel):
    listingId: int
    checkIn: str
    checkOut: str
    guests: int


@router.post("/bookings")
def create_booking(body: BookingIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    b = services.create_booking(db, u, body.listingId, _date(body.checkIn), _date(body.checkOut), body.guests)
    l = db.get(m.Listing, b.listing_id)
    return booking_json(b, l.name, image=l.image)


@router.get("/bookings/me")
def my_bookings(status: str = "", u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    services.complete_past(db)
    q = (select(m.Booking, m.Listing.name, m.Listing.image).join(m.Listing, m.Listing.id == m.Booking.listing_id)
         .where(m.Booking.user_id == u.id).order_by(m.Booking.check_in.desc()))
    if status:
        q = q.where(m.Booking.status == status)
    return [booking_json(b, name, image=img) for b, name, img in db.execute(q).all()]


@router.post("/bookings/{booking_id}/cancel")
def cancel(booking_id: int, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    return {"refund": services.cancel_booking(db, u, booking_id)}


# ---------- Đánh giá ----------
class ReviewIn(BaseModel):
    rating: int
    content: str


@router.get("/listings/{listing_id}/review-state")
def review_state(listing_id: int, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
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
                      .order_by(m.Notification.id.desc()))
    return [{"title": n.title, "content": n.content, "createdAt": fmt_dt(n.created_at)} for n in rows]
