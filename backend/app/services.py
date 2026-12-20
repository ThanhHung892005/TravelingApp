"""Logic nghiệp vụ dùng CSDL (port từ DatabaseHelper). Router chỉ gọi các hàm này."""
import random
import re
from datetime import date, timedelta

from sqlalchemy import and_, case, delete, exists, func, or_, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from . import cache
from . import models as m
from . import rules
from .deps import fail
from .seed import recalc_rating

CATEGORIES = {"Beach", "Mountain", "Camping", "City", "Rural"}
TYPES = {"Entire place", "Private room", "Dormitory"}
SORTS = {"rating_desc": [m.Listing.rating.desc(), m.Listing.id],
         "price_asc": [m.Listing.price.asc(), m.Listing.id],
         "price_desc": [m.Listing.price.desc(), m.Listing.id]}


def notify(db: Session, user_id: int, title: str, content: str, booking_id: int | None = None,
           event: str | None = None):
    """event: 'confirmed' / 'cancelled' / 'host-confirmed' ... -> event_key = event:booking_id"""
    key = f"{event}:{booking_id}" if event and booking_id else event
    db.add(m.Notification(user_id=user_id, title=title, content=content, booking_id=booking_id, event_key=key))
    cache.cache_delete(f"cache:unread:{user_id}")


def complete_past(db: Session):
    """Đơn đã qua ngày trả phòng tự chuyển PAID -> COMPLETED (chặn chạy lặp bằng Redis 1 lần/ngày)."""
    if not cache.run_once_per_window(f"job:complete_past:{rules.today().isoformat()}", 86400):
        return
    db.execute(update(m.Booking).where(m.Booking.status == "PAID", m.Booking.check_out < rules.today())
               .values(status="COMPLETED"))
    db.commit()


# ---------------- Chỗ ở ----------------
def host_active():
    """Bỏ chỗ ở của chủ nhà đang bị khoá."""
    return or_(m.Listing.host_id.is_(None),
               ~m.Listing.host_id.in_(select(m.User.id).where(m.User.locked.is_(True))))


def domestic_listing():
    return m.Listing.location.regexp_match(rules.VIETNAM_LOCATION_PATTERN, flags="i")


def get_domestic_listing(db: Session, listing_id: int) -> m.Listing:
    listing = db.get(m.Listing, listing_id)
    if listing is None or not rules.is_vietnam(listing.location):
        fail(404, "Không tìm thấy chỗ ở")
    return listing


def is_bookable(db: Session, l: m.Listing | None) -> bool:
    if l is None or l.hidden or not rules.is_vietnam(l.location):
        return False
    host = db.get(m.User, l.host_id) if l.host_id else None
    return host is None or not host.locked


def overlap(listing_col, ci_col, co_col, ci: date, co: date):
    return and_(ci_col < co, co_col > ci)


def search_listings(db: Session, category="", location="", max_price=0, type_="", amenities="",
                    guests=0, check_in: date | None = None, check_out: date | None = None,
                    sort="rating_desc", query="", children=0, min_bedrooms=0):
    # App chỉ hiện chỗ ở trong Việt Nam; "location" có thể là miền (North/Central/South) hoặc chữ tự do
    q = select(m.Listing).where(m.Listing.hidden.is_(False), host_active(), domestic_listing())
    if category:
        q = q.where(m.Listing.category == category)
    if location in rules.VN_REGIONS:
        q = q.where(or_(*[m.Listing.location.ilike(f"{city},%") for city in rules.VN_REGIONS[location]]))
    elif location and location.casefold() not in {"anywhere", "vietnam", "việt nam"}:
        q = q.where(m.Listing.location.ilike(f"%{location}%"))
    if max_price > 0:
        q = q.where(m.Listing.price <= max_price)
    if type_:
        q = q.where(m.Listing.type == type_)
    if min_bedrooms > 0:
        q = q.where(m.Listing.bedrooms >= min_bedrooms)
    if guests > 0:
        q = q.where(m.Listing.guests_max >= guests,
                    func.coalesce(m.Listing.max_adults, m.Listing.guests_max) >= guests - children,
                    m.Listing.child_limit >= children)
    if check_in and check_out:
        busy = select(m.Booking.listing_id).where(m.Booking.status != "CANCELLED",
                                                  m.Booking.check_in < check_out, m.Booking.check_out > check_in)
        blocked = select(m.BlockedDate.listing_id).where(m.BlockedDate.date_from < check_out,
                                                         m.BlockedDate.date_to > check_in)
        q = q.where(~m.Listing.id.in_(busy), ~m.Listing.id.in_(blocked))
    for a in [x.strip() for x in amenities.split(",") if x.strip()]:
        q = q.where(m.Listing.amenities.ilike(f"%{a}%"))
    rows = db.scalars(q.order_by(*SORTS.get(sort, SORTS["rating_desc"]))).all()
    if query and query.strip():   # lọc chữ bằng Python để so được không dấu
        rows = [l for l in rows if rules.text_matches(query, l.name, l.location)]
    return rows


def is_blocked(db: Session, listing_id: int, date_from: date, date_to: date) -> bool:
    return db.scalar(select(exists().where(m.BlockedDate.listing_id == listing_id,
                                           m.BlockedDate.date_from < date_to,
                                           m.BlockedDate.date_to > date_from)))


def has_booking(db: Session, listing_id: int, ci: date, co: date) -> bool:
    return db.scalar(select(exists().where(m.Booking.listing_id == listing_id, m.Booking.status != "CANCELLED",
                                           m.Booking.check_in < co, m.Booking.check_out > ci)))


# ---------------- Giữ chỗ ----------------
def held_by_other(db: Session, user_id: int, listing_id: int, ci: date, co: date) -> bool:
    return payment_holds_dates(db, listing_id, ci, co) or db.scalar(select(exists().where(
                                           m.Hold.listing_id == listing_id, m.Hold.user_id != user_id,
                                           m.Hold.expires_at > m.now(), m.Hold.check_in < co, m.Hold.check_out > ci)))


def payment_holds_dates(db: Session, listing_id: int, ci: date, co: date) -> bool:
    p = m.VnpayPayment
    return db.scalar(select(exists().where(p.listing_id == listing_id, p.status == "PENDING",
                                           p.expires_at > p.now(), p.check_in < co, p.check_out > ci)))


def own_booking(db: Session, user_id: int, listing_id: int, ci: date, co: date) -> bool:
    return db.scalar(select(exists().where(m.Booking.user_id == user_id, m.Booking.listing_id == listing_id,
                                           m.Booking.status != "CANCELLED", m.Booking.check_in == ci,
                                           m.Booking.check_out == co)))


def overlaps_own_listing(db: Session, user_id: int, listing_id: int, ci: date, co: date) -> bool:
    """Chính mình đã có đơn chồng ngày Ở CHỖ NÀY (chỗ khác thì được: một người đặt nhiều chỗ cùng ngày)."""
    return db.scalar(select(exists().where(m.Booking.user_id == user_id, m.Booking.listing_id == listing_id,
                                           m.Booking.status != "CANCELLED",
                                           m.Booking.check_in < co, m.Booking.check_out > ci)))


def hold_dates(db: Session, user: m.User, listing_id: int, ci: date, co: date) -> int:
    """Giữ chỗ 10 phút; trả số giây còn lại. Gọi lại cùng chỗ, cùng ngày thì không cộng thêm giờ."""
    l = db.scalar(select(m.Listing).where(m.Listing.id == listing_id).with_for_update())
    if l is None:
        fail(404, "Không tìm thấy chỗ ở")
    if user.role == "ADMIN" or l.host_id == user.id or not is_bookable(db, l):
        fail(409, "Chỗ ở này không đặt được")
    if not rules.is_valid_stay(ci, co, rules.today()):
        fail(400, "Ngày không hợp lệ")
    if own_booking(db, user.id, listing_id, ci, co):   # gửi lại sau khi mất mạng
        return rules.HOLD_MINUTES * 60
    if has_booking(db, listing_id, ci, co) or is_blocked(db, listing_id, ci, co):
        fail(409, "Chỗ ở đã kín ngày này")
    if held_by_other(db, user.id, listing_id, ci, co):
        fail(409, "Có người đang thanh toán cho ngày này. Hãy thử lại sau ít phút.")
    h = db.get(m.Hold, user.id)
    same = h is not None and (h.listing_id, h.check_in, h.check_out) == (listing_id, ci, co) and h.expires_at > m.now()
    if not same:
        if h is None:
            h = m.Hold(user_id=user.id)
            db.add(h)
        h.listing_id, h.check_in, h.check_out = listing_id, ci, co
        h.expires_at = m.now() + timedelta(minutes=rules.HOLD_MINUTES)
    db.commit()
    return int((h.expires_at - m.now()).total_seconds())


def release_hold(db: Session, user: m.User) -> None:
    db.execute(delete(m.Hold).where(m.Hold.user_id == user.id))
    db.commit()


# ---------------- Đặt phòng ----------------
def guest_capacity_error(listing: m.Listing, guests: int, children: int) -> str | None:
    if guests < 1 or guests > listing.guests_max:
        return f"Chỗ ở này nhận tối đa {listing.guests_max} khách"
    if not 0 <= children < guests:
        return "Cần ít nhất 1 người lớn và số trẻ em hợp lệ"
    max_adults = listing.max_adults or listing.guests_max
    if guests - children > max_adults:
        return f"Chỗ ở này nhận tối đa {max_adults} người lớn"
    max_children = listing.child_limit
    if children > max_children:
        return f"Chỗ ở này nhận tối đa {max_children} trẻ em"
    return None


def create_booking(db: Session, user: m.User, listing_id: int, ci: date, co: date, guests: int,
                   payment_method: str, expected_total: float, policy_version: str,
                   policy_reviewed: bool, request_key: str | None = None, children: int = 0) -> m.Booking:
    # Khoá dòng chỗ ở và dòng người dùng: hai người đặt cùng lúc sẽ được xử lý lần lượt
    l = db.scalar(select(m.Listing).where(m.Listing.id == listing_id).with_for_update())
    db.scalar(select(m.User).where(m.User.id == user.id).with_for_update())
    if request_key:   # bấm đặt hai lần (hoặc gửi lại sau khi mất mạng): trả đơn đã tạo
        old = db.scalar(select(m.Booking).where(m.Booking.user_id == user.id, m.Booking.request_key == request_key))
        if old:   # chỉ trả đơn cũ khi đúng là cùng một lần đặt
            if old.status == "CANCELLED" or (old.listing_id, old.check_in, old.check_out, old.guests) \
                    != (listing_id, ci, co, guests):
                fail(409, "Yêu cầu đặt chỗ này đã dùng rồi. Hãy quay lại và đặt lại.")
            return old
    payment_label = rules.DEMO_PAYMENT_METHODS.get(payment_method)
    total = validate_booking(db, user, l, ci, co, guests, children, expected_total,
                             policy_version, policy_reviewed)
    if payment_label is None:
        fail(400, "Chỉ hỗ trợ chuyển khoản ngân hàng và MoMo")
    try:
        b = record_paid_booking(db, user.id, l, ci, co, guests, total, l.price,
                                l.policy_version, l.policy_zone, payment_label, request_key)
    except IntegrityError:
        fail(409, "Chỗ ở đã kín ngày này")
    db.execute(delete(m.Hold).where(m.Hold.user_id == user.id))
    db.commit()
    return b


def validate_booking(db: Session, user: m.User, l: m.Listing | None, ci: date, co: date,
                     guests: int, children: int, expected_total: float, policy_version: str,
                     policy_reviewed: bool) -> float:
    if l is None:
        fail(404, "Không tìm thấy chỗ ở")
    if user.role == "ADMIN":
        fail(403, "Admin không đặt phòng")
    if not is_bookable(db, l):
        fail(409, "Chỗ ở này hiện không nhận đặt")
    if l.host_id == user.id:
        fail(403, "Không đặt được chỗ của chính mình")
    capacity_error = guest_capacity_error(l, guests, children)
    if capacity_error:
        fail(400, capacity_error)
    if not rules.is_valid_stay(ci, co, rules.today()):
        fail(400, f"Ngày không hợp lệ (tối đa {rules.MAX_NIGHTS} đêm, trong {rules.MAX_DAYS_AHEAD} ngày tới)")
    total = rules.total(l.price, rules.nights(ci, co))
    if abs(expected_total - total) > 0.01 or policy_version != l.policy_version:
        fail(409, "Giá hoặc chính sách huỷ đã thay đổi. Hãy xem lại thanh toán.")
    if not policy_reviewed:
        fail(400, "Cần xem chính sách huỷ trước khi đặt")
    if own_booking(db, user.id, l.id, ci, co):
        fail(409, "Bạn đã đặt chỗ này cho ngày này rồi. Xem ở mục Đặt chỗ.")
    if has_booking(db, l.id, ci, co) or is_blocked(db, l.id, ci, co):
        fail(409, "Chỗ ở đã kín ngày này")
    if held_by_other(db, user.id, l.id, ci, co):
        fail(409, "Có người đang thanh toán cho ngày này. Hãy thử lại sau ít phút.")
    return total


def record_paid_booking(db: Session, user_id: int, l: m.Listing, ci: date, co: date,
                        guests: int, total: float, nightly_rate: int, policy_version: str,
                        policy_zone: str | None, payment_label: str, request_key: str | None = None) -> m.Booking:
    b = m.Booking(user_id=user_id, listing_id=l.id, check_in=ci, check_out=co, guests=guests,
                  total=total, status="PAID", ref_code="".join(random.choices("0123456789", k=14)),
                  nightly_rate=nightly_rate, service_fee=rules.fee(nightly_rate * rules.nights(ci, co)),
                  payment_method=payment_label,
                  policy_version=policy_version, policy_zone=policy_zone,
                  device_policy_zone=policy_zone is None, request_key=request_key)
    with db.begin_nested():
        db.add(b)
        db.flush()
    note = f"{l.name} ({ci.isoformat()} → {co.isoformat()}), mã {b.ref_code}"
    notify(db, user_id, "Đặt phòng thành công", note, b.id, "confirmed")
    if l.host_id and l.host_id != user_id:
        notify(db, l.host_id, "Có đơn đặt mới", note, None, f"host-confirmed:{b.id}")
    return b


def cancel_quote(b: m.Booking) -> float | None:
    """Số tiền hoàn nếu huỷ ngay bây giờ; None nếu không huỷ được."""
    if not rules.can_cancel(b.status, b.check_in, None if b.device_policy_zone else b.policy_zone):
        return None
    zone = None if b.device_policy_zone else b.policy_zone
    return rules.policy_refund(float(b.total), b.check_in, b.policy_version, zone)


def cancel_booking(db: Session, user: m.User, booking_id: int, expected_refund: float | None = None,
                   reason: str = "") -> float:
    b = db.scalar(select(m.Booking).where(m.Booking.id == booking_id, m.Booking.user_id == user.id,
                                          m.Booking.status == "PAID").with_for_update())
    if b is None:
        fail(409, "Không huỷ được đơn này")
    refund = cancel_quote(b)
    if refund is None:
        fail(409, "Đơn đã qua ngày nhận phòng")
    if expected_refund is not None and abs(expected_refund - refund) > 0.01:
        fail(409, "Ước tính hoàn tiền đã thay đổi. Hãy xem lại và xác nhận lần nữa.")
    b.refund = refund
    b.status = "CANCELLED"
    b.cancel_reason = (reason or "").strip()[:200]
    l = db.get(m.Listing, b.listing_id)
    notify(db, user.id, "Đã huỷ đặt phòng", f"{b.ref_code} - hoàn {rules.money(refund)}", b.id, "cancelled")
    if l.host_id and l.host_id != user.id:
        notify(db, l.host_id, "Khách đã huỷ đơn", f"{l.name}, mã {b.ref_code}", None, f"host-cancelled:{b.id}")
    db.commit()
    return refund


# ---------------- Đánh giá ----------------
def create_review(db: Session, user: m.User, listing_id: int, rating: int, content: str) -> m.Review:
    if not 1 <= rating <= 5 or not content or not content.strip():
        fail(400, "Cần 1-5 sao và nội dung")
    complete_past(db)
    l = db.scalar(select(m.Listing).where(m.Listing.id == listing_id).with_for_update())
    if l is None or not rules.is_vietnam(l.location):
        fail(404, "Không tìm thấy chỗ ở")
    done = db.scalar(select(exists().where(m.Booking.user_id == user.id, m.Booking.listing_id == listing_id,
                                           m.Booking.status == "COMPLETED")))
    if not done:
        fail(403, "Chỉ đánh giá được sau khi đã ở")
    if db.scalar(select(exists().where(m.Review.user_id == user.id, m.Review.listing_id == listing_id))):
        fail(409, "Bạn đã đánh giá chỗ ở này")
    r = m.Review(user_id=user.id, listing_id=listing_id, rating=rating, content=content.strip())
    db.add(r)
    db.flush()
    recalc_rating(db, listing_id)
    if l.host_id:
        notify(db, l.host_id, "Có đánh giá mới", f"{user.name} đánh giá {l.name}: {rating} sao")
    db.commit()
    cache.cache_delete(f"cache:listing:{listing_id}", f"cache:reviews:{listing_id}")
    return r


# ---------------- Khoá tài khoản ----------------
# ---------------- Đơn xin làm chủ nhà ----------------
# ---------------- Chủ nhà ----------------
