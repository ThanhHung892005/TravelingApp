"""Phụ thuộc dùng chung: người dùng hiện tại (JWT), kiểm tra vai trò, hàm chuyển đối tượng -> JSON."""
from datetime import date, datetime

from fastapi import Depends, Header, HTTPException
from sqlalchemy.orm import Session

from . import models as m
from .db import get_db
from .rules import locality_name
from .security import read_token


def fail(status: int, msg: str):
    raise HTTPException(status_code=status, detail=msg)


def current_user(authorization: str | None = Header(default=None), db: Session = Depends(get_db)) -> m.User:
    if not authorization or not authorization.lower().startswith("bearer "):
        fail(401, "Chưa đăng nhập")
    uid = read_token(authorization[7:])
    u = db.get(m.User, uid) if uid else None
    if u is None:
        fail(401, "Phiên đăng nhập không hợp lệ")
    if u.locked:
        fail(401, "Tài khoản đã bị khoá")      # 401: app tự đăng xuất
    return u


def require_role(*roles: str):
    def dep(u: m.User = Depends(current_user)) -> m.User:
        if u.role not in roles:
            fail(403, "Không đủ quyền")
        return u
    return dep


def fmt_dt(d: datetime | None) -> str:
    return d.strftime("%Y-%m-%d %H:%M") if d else ""


def fmt_d(d: date | None) -> str:
    return d.isoformat() if d else ""


def user_json(u: m.User) -> dict:
    return {"id": u.id, "name": u.name, "email": u.email, "role": u.role or "GUEST",
            "phone": u.phone or "", "locked": bool(u.locked),
            "contactEmail": u.contact_email or "", "hasAvatar": bool(u.avatar), "needsProfile": bool(u.needs_profile)}


def listing_json(l: m.Listing) -> dict:
    return {"id": l.id, "name": l.name, "location": l.location, "category": l.category, "type": l.type,
            "locality": locality_name(l.location),
            "price": l.price, "bedrooms": l.bedrooms, "beds": l.beds, "baths": l.baths,
            "guestsMax": l.guests_max,
            "maxAdults": l.max_adults or l.guests_max, "maxChildren": l.child_limit,
            "sharedGuestCapacity": l.max_adults is None, "image": l.image, "description": l.description,
            "amenities": l.amenities, "rating": float(l.rating or 0), "hostId": l.host_id or 0,
            "hidden": bool(l.hidden), "address": l.address or "", "coordinates": l.coordinates or "",
            "galleryImages": l.gallery_images or "",
            "policyVersion": l.policy_version or "local-demo-v1", "policyZone": l.policy_zone or ""}


def booking_json(b: m.Booking, listing_name: str, guest_name: str = "", image: str = "room1") -> dict:
    return {"id": b.id, "listingId": b.listing_id, "listingName": listing_name,
            "checkIn": fmt_d(b.check_in), "checkOut": fmt_d(b.check_out), "guests": b.guests,
            "total": float(b.total), "status": b.status, "refCode": b.ref_code,
            "refund": float(b.refund or 0), "guestName": guest_name, "guestId": b.user_id, "listingImage": image,
            "createdAt": fmt_dt(b.created_at), "policyVersion": b.policy_version or "local-demo-v1",
            "policyZone": b.policy_zone or "", "devicePolicyZone": bool(b.device_policy_zone),
            "nightlyRate": b.nightly_rate, "serviceFee": float(b.service_fee) if b.service_fee is not None else None,
            "paymentMethod": (b.payment_method or "").removesuffix(" (demo)")}


def review_json(r: m.Review, user_name: str, listing_name: str = "") -> dict:
    return {"id": r.id, "userName": user_name, "listingName": listing_name, "rating": r.rating,
            "content": r.content, "createdAt": fmt_dt(r.created_at)}


def request_json(r: m.HostRequest, email: str) -> dict:
    return {"id": r.id, "userId": r.user_id, "userEmail": email, "fullName": r.full_name,
            "phone": r.phone, "address": r.address, "description": r.description,
            "status": r.status, "reason": r.reason or "", "createdAt": fmt_dt(r.created_at)}
