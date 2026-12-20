"""Chủ nhà: đơn xin làm chủ nhà, chỗ ở, lịch bận, đơn đặt, doanh thu, đánh giá."""
from datetime import date

import base64

from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import models as m
from .. import rules, services
from ..db import get_db
from ..deps import booking_json, current_user, fail, listing_json, request_json, require_role, review_json

router = APIRouter(prefix="/host", tags=["host"])
host_only = require_role("HOST")


class RequestIn(BaseModel):
    fullName: str
    phone: str
    address: str
    description: str


@router.get("/requests/latest")
def latest_request(u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    r = services.latest_request(db, u.id)
    return request_json(r, u.email) if r else None


@router.post("/requests")
def submit_request(body: RequestIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    services.submit_request(db, u, body.fullName, body.phone, body.address, body.description)
    return {"ok": True}


class ListingIn(BaseModel):
    name: str
    location: str
    category: str
    type: str
    price: int
    bedrooms: int
    beds: int
    baths: int
    guestsMax: int
    maxAdults: int | None = None       # gửi kèm maxChildren thì guestsMax = tổng hai số
    maxChildren: int = 0
    galleryImages: str | None = None   # None = giữ nguyên
    image: str = "room1"
    address: str | None = None         # None = giữ nguyên (đăng mới thì bắt buộc)
    coordinates: str | None = None     # "vĩ độ,kinh độ"; "" = không có
    description: str = ""
    amenities: str = ""


def _coordinates(text: str) -> str:
    try:
        lat, lng = (float(x) for x in text.split(","))
    except ValueError:
        fail(400, "Toạ độ không hợp lệ")
    if not (-90 <= lat <= 90 and -180 <= lng <= 180):
        fail(400, "Toạ độ không hợp lệ")
    return f"{lat},{lng}"


def _fields(b: ListingIn) -> dict:
    f = b.model_dump()
    if f["maxAdults"] is not None:
        f["guestsMax"] = f["maxAdults"] + f["maxChildren"]
    services.check_listing_fields(f)
    if f["address"] is not None:
        f["address"] = f["address"].strip()
        if not 5 <= len(f["address"]) <= 200:
            fail(400, "Địa chỉ phải từ 5 đến 200 ký tự")
    if f["coordinates"]:
        f["coordinates"] = _coordinates(f["coordinates"])
    return f


def _apply(l: m.Listing, f: dict):
    l.name, l.location, l.category, l.type = f["name"].strip(), f["location"].strip(), f["category"], f["type"]
    l.price, l.bedrooms, l.beds, l.baths, l.guests_max = f["price"], f["bedrooms"], f["beds"], f["baths"], f["guestsMax"]
    l.max_adults, l.max_children = f["maxAdults"], f["maxChildren"] if f["maxAdults"] is not None else 0
    l.description, l.amenities = f["description"].strip(), f["amenities"]
    l.image = f["image"] or "room1"
    if f["galleryImages"] is not None:
        l.gallery_images = f["galleryImages"]
    if f["address"] is not None:
        l.address = f["address"]
    if f["coordinates"] is not None:
        l.coordinates = f["coordinates"]


class ImageIn(BaseModel):
    data: str                          # JPEG base64


@router.post("/images")
def upload_image(body: ImageIn, u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    try:
        head = base64.b64decode(body.data[:16])
    except ValueError:
        head = b""
    if len(body.data) > 2_800_000:                 # ~2 MB ảnh
        fail(413, "Ảnh quá lớn")
    if not (head.startswith(b"\xff\xd8") or head.startswith(b"\x89PNG")):
        fail(400, "Chỉ nhận ảnh JPEG hoặc PNG")
    img = m.ListingImage(host_id=u.id, data=body.data)
    db.add(img)
    db.commit()
    return {"name": f"img:{img.id}"}


@router.get("/listings")
def my_listings(u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    rows = db.scalars(select(m.Listing).where(m.Listing.host_id == u.id, services.domestic_listing())
                      .order_by(m.Listing.id.desc()))
    return [listing_json(l) for l in rows]


@router.post("/listings")
def create_listing(body: ListingIn, u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    f = _fields(body)
    if f["address"] is None:
        fail(400, "Hãy nhập địa chỉ chỗ ở")
    services.check_images(db, u.id, f)
    l = m.Listing(host_id=u.id, rating=0)
    _apply(l, f)
    db.add(l)
    db.commit()
    return listing_json(l)


def _own(db: Session, host: m.User, listing_id: int) -> m.Listing:
    l = db.get(m.Listing, listing_id)
    if l is None or l.host_id != host.id:
        fail(404, "Không tìm thấy chỗ ở của bạn")
    return l


@router.put("/listings/{listing_id}")
def update_listing(listing_id: int, body: ListingIn, u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    l = _own(db, u, listing_id)
    f = _fields(body)
    services.check_images(db, u.id, f)
    _apply(l, f)
    db.commit()
    return listing_json(l)


class HiddenIn(BaseModel):
    hidden: bool


@router.put("/listings/{listing_id}/hidden")
def set_hidden(listing_id: int, body: HiddenIn, u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    _own(db, u, listing_id).hidden = body.hidden
    db.commit()
    return {"ok": True}


# ---------- Lịch bận ----------
class BlockIn(BaseModel):
    dateFrom: str
    dateTo: str


@router.get("/listings/{listing_id}/blocked")
def blocked(listing_id: int, u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    _own(db, u, listing_id)
    rows = db.scalars(select(m.BlockedDate).where(m.BlockedDate.listing_id == listing_id)
                      .order_by(m.BlockedDate.date_from))
    return [{"id": b.id, "dateFrom": b.date_from.isoformat(), "dateTo": b.date_to.isoformat()} for b in rows]


@router.post("/listings/{listing_id}/blocked")
def add_blocked(listing_id: int, body: BlockIn, u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    listing = db.scalar(select(m.Listing).where(m.Listing.id == listing_id).with_for_update())
    if listing is None or listing.host_id != u.id:
        fail(404, "Không tìm thấy chỗ ở của bạn")
    try:
        f, t = date.fromisoformat(body.dateFrom), date.fromisoformat(body.dateTo)
    except ValueError:
        fail(400, "Ngày không đúng định dạng")
    if not rules.is_valid_block(f, t, rules.today()):
        fail(400, f"Khoảng chặn không hợp lệ (tối đa {rules.MAX_BLOCK_DAYS} ngày, không ở quá khứ)")
    if services.is_blocked(db, listing_id, f, t):
        fail(409, "Chồng lên lịch bận đã có")
    if services.has_booking(db, listing_id, f, t):
        fail(409, "Đã có khách đặt trong khoảng này")
    if services.payment_holds_dates(db, listing_id, f, t):
        fail(409, "Có khách đang thanh toán trong khoảng này")
    b = m.BlockedDate(listing_id=listing_id, date_from=f, date_to=t)
    db.add(b)
    db.commit()
    return {"id": b.id}


@router.delete("/blocked/{blocked_id}")
def remove_blocked(blocked_id: int, u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    b = db.get(m.BlockedDate, blocked_id)
    l = db.get(m.Listing, b.listing_id) if b else None
    if b is None or l.host_id != u.id:
        fail(404, "Không tìm thấy lịch bận")
    db.delete(b)
    db.commit()
    return {"ok": True}


# ---------- Báo cáo ----------
@router.get("/bookings")
def host_bookings(u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    services.complete_past(db)
    q = (select(m.Booking, m.Listing.name, m.User.name, m.Listing.image)
         .join(m.Listing, m.Listing.id == m.Booking.listing_id).join(m.User, m.User.id == m.Booking.user_id)
         .where(m.Listing.host_id == u.id).order_by(m.Booking.check_in.desc()))
    return [booking_json(b, ln, gn, img) for b, ln, gn, img in db.execute(q).all()]


@router.get("/revenue")
def revenue(u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    services.complete_past(db)
    return services.revenue_by_month(db, u.id)


@router.get("/reviews")
def host_reviews(u: m.User = Depends(host_only), db: Session = Depends(get_db)):
    q = (select(m.Review, m.User.name, m.Listing.name)
         .join(m.User, m.User.id == m.Review.user_id).join(m.Listing, m.Listing.id == m.Review.listing_id)
         .where(m.Listing.host_id == u.id).order_by(m.Review.id.desc()))
    return [review_json(r, un, ln) for r, un, ln in db.execute(q).all()]
