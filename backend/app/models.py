"""8 bảng, giống SQLite bản 9 nhưng dùng kiểu của PostgreSQL (DATE, TIMESTAMP, NUMERIC, CHECK)."""
from datetime import date, datetime, timezone

from pgvector.sqlalchemy import Vector
from sqlalchemy import (case, func, BigInteger, Boolean, CheckConstraint, Date, DateTime, ForeignKey, Index, Integer,
                        Numeric, String, Text, UniqueConstraint, text)
from sqlalchemy.ext.hybrid import hybrid_property
from sqlalchemy.orm import Mapped, mapped_column

from .db import Base


def now():
    return datetime.now().replace(microsecond=0)


class User(Base):
    __tablename__ = "users"
    id: Mapped[int] = mapped_column(primary_key=True)
    email: Mapped[str] = mapped_column(String(120), unique=True)
    name: Mapped[str] = mapped_column(String(60))
    password_hash: Mapped[str] = mapped_column(String(200))
    role: Mapped[str] = mapped_column(String(10), default="GUEST")
    phone: Mapped[str] = mapped_column(String(15), default="")
    locked: Mapped[bool] = mapped_column(Boolean, default=False)
    contact_email: Mapped[str] = mapped_column(String(120), default="")     # email liên hệ (tuỳ chọn)
    avatar: Mapped[str] = mapped_column(Text, default="")                   # ảnh đại diện dạng base64
    needs_profile: Mapped[bool] = mapped_column(Boolean, default=False)     # mới đăng ký, chưa điền đủ hồ sơ
    __table_args__ = (CheckConstraint("role IN ('GUEST','HOST','ADMIN')", name="ck_user_role"),)


class ListingImage(Base):
    """Ảnh chủ nhà tải lên; chỗ ở tham chiếu bằng tên "img:<id>"."""
    __tablename__ = "listing_images"
    id: Mapped[int] = mapped_column(primary_key=True)
    host_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True)
    data: Mapped[str] = mapped_column(Text)                                 # JPEG dạng base64


class Listing(Base):
    __tablename__ = "listings"
    id: Mapped[int] = mapped_column(primary_key=True)
    host_id: Mapped[int | None] = mapped_column(ForeignKey("users.id"), index=True)
    name: Mapped[str] = mapped_column(String(80))
    location: Mapped[str] = mapped_column(String(120))
    category: Mapped[str] = mapped_column(String(10))
    type: Mapped[str] = mapped_column(String(20))
    price: Mapped[int] = mapped_column(Integer)
    bedrooms: Mapped[int] = mapped_column(Integer, default=1)
    beds: Mapped[int] = mapped_column(Integer, default=1)
    baths: Mapped[int] = mapped_column(Integer, default=1)
    guests_max: Mapped[int] = mapped_column(Integer, default=2)
    image: Mapped[str] = mapped_column(String(40), default="room1")
    description: Mapped[str] = mapped_column(Text, default="")
    amenities: Mapped[str] = mapped_column(String(500), default="")
    rating: Mapped[float] = mapped_column(Numeric(2, 1), default=0)
    hidden: Mapped[bool] = mapped_column(Boolean, default=False)
    max_adults: Mapped[int | None] = mapped_column(Integer)                 # trống = bằng guests_max
    max_children: Mapped[int] = mapped_column(Integer, default=0)
    gallery_images: Mapped[str] = mapped_column(Text, default="")   # tên ảnh, đúng thứ tự thêm
    address: Mapped[str] = mapped_column(String(200), default="")
    coordinates: Mapped[str] = mapped_column(String(40), default="")   # "vĩ độ,kinh độ", có thể trống
    policy_version: Mapped[str] = mapped_column(String(30), default="local-demo-v1")
    policy_zone: Mapped[str | None] = mapped_column(String(40))             # múi giờ chỗ ở; trống = múi giờ thiết bị
    __table_args__ = (CheckConstraint("price > 0", name="ck_listing_price"),)

    @hybrid_property
    def child_limit(self) -> int:
        if self.max_adults is None:
            return self.guests_max - 1
        return self.max_children or 0

    @child_limit.expression
    def child_limit(cls):
        return case((cls.max_adults.is_(None), cls.guests_max - 1),
                    else_=func.coalesce(cls.max_children, 0))


class Booking(Base):
    __tablename__ = "bookings"
    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True)
    listing_id: Mapped[int] = mapped_column(ForeignKey("listings.id"))
    check_in: Mapped[date] = mapped_column(Date)
    check_out: Mapped[date] = mapped_column(Date)
    guests: Mapped[int] = mapped_column(Integer)
    total: Mapped[float] = mapped_column(Numeric(12, 2))
    status: Mapped[str] = mapped_column(String(10))
    ref_code: Mapped[str] = mapped_column(String(30), default="")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=now)
    refund: Mapped[float] = mapped_column(Numeric(12, 2), default=0)
    # Ảnh chụp lúc thanh toán: giá/đêm, phí, phương thức, chính sách huỷ
    nightly_rate: Mapped[int | None] = mapped_column(Integer)
    service_fee: Mapped[float | None] = mapped_column(Numeric(12, 2))
    payment_method: Mapped[str | None] = mapped_column(String(60))
    policy_version: Mapped[str] = mapped_column(String(30), default="local-demo-v1")
    policy_zone: Mapped[str | None] = mapped_column(String(40))
    device_policy_zone: Mapped[bool] = mapped_column(Boolean, default=True)
    request_key: Mapped[str | None] = mapped_column(String(60))             # chống bấm đặt hai lần
    cancel_reason: Mapped[str] = mapped_column(String(200), default="")
    __table_args__ = (
        UniqueConstraint("user_id", "request_key", name="uq_booking_request"),
        CheckConstraint("status IN ('PAID','COMPLETED','CANCELLED')", name="ck_booking_status"),
        CheckConstraint("check_in < check_out", name="ck_booking_dates"),
        Index("idx_booking_listing", "listing_id", "check_in"),
    )


class VnpayPayment(Base):
    __tablename__ = "vnpay_payments"
    reference: Mapped[str] = mapped_column(String(32), primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True)
    listing_id: Mapped[int] = mapped_column(ForeignKey("listings.id"), index=True)
    request_key: Mapped[str] = mapped_column(String(60))
    check_in: Mapped[date] = mapped_column(Date)
    check_out: Mapped[date] = mapped_column(Date)
    guests: Mapped[int] = mapped_column(Integer)
    children: Mapped[int] = mapped_column(Integer)
    total_usd: Mapped[float] = mapped_column(Numeric(12, 2))
    amount_minor: Mapped[int] = mapped_column(BigInteger)
    nightly_rate: Mapped[int] = mapped_column(Integer)
    policy_version: Mapped[str] = mapped_column(String(30))
    policy_zone: Mapped[str | None] = mapped_column(String(40))
    status: Mapped[str] = mapped_column(String(16), default="PENDING")
    created_at: Mapped[datetime] = mapped_column(DateTime)
    expires_at: Mapped[datetime] = mapped_column(DateTime)
    last_queried_at: Mapped[datetime | None] = mapped_column(DateTime)
    booking_id: Mapped[int | None] = mapped_column(ForeignKey("bookings.id"), unique=True)
    provider_transaction: Mapped[str | None] = mapped_column(String(32), unique=True)
    response_code: Mapped[str | None] = mapped_column(String(8))
    __table_args__ = (UniqueConstraint("user_id", "request_key", name="uq_vnpay_payment_request"),)

    @staticmethod
    def now():
        return datetime.now(timezone.utc).replace(tzinfo=None, microsecond=0)


class Hold(Base):
    """Giữ chỗ trong lúc thanh toán. Mỗi người chỉ giữ một chỗ một lúc."""
    __tablename__ = "holds"
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    listing_id: Mapped[int] = mapped_column(ForeignKey("listings.id", ondelete="CASCADE"), index=True)
    check_in: Mapped[date] = mapped_column(Date)
    check_out: Mapped[date] = mapped_column(Date)
    expires_at: Mapped[datetime] = mapped_column(DateTime)


class Favorite(Base):
    __tablename__ = "favorites"
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    listing_id: Mapped[int] = mapped_column(ForeignKey("listings.id", ondelete="CASCADE"), primary_key=True)
    created_at: Mapped[datetime] = mapped_column(DateTime, server_default=func.now())   # để xếp mới lưu lên đầu


class Review(Base):
    __tablename__ = "reviews"
    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"))
    listing_id: Mapped[int] = mapped_column(ForeignKey("listings.id"), index=True)
    rating: Mapped[int] = mapped_column(Integer)
    content: Mapped[str] = mapped_column(Text)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=now)
    __table_args__ = (UniqueConstraint("user_id", "listing_id"),
                      CheckConstraint("rating BETWEEN 1 AND 5", name="ck_review_rating"))


class Notification(Base):
    __tablename__ = "notifications"
    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    title: Mapped[str] = mapped_column(String(120))
    content: Mapped[str] = mapped_column(Text)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=now)
    booking_id: Mapped[int | None] = mapped_column(Integer)
    event_key: Mapped[str | None] = mapped_column(String(60))
    read_at: Mapped[datetime | None] = mapped_column(DateTime)


class ChatMessage(Base):
    """Tin nhắn hỗ trợ (demo). thread_id = 0 là hỗ trợ chung, còn lại là mã đơn đặt."""
    __tablename__ = "chat_messages"
    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    thread_id: Mapped[int] = mapped_column(Integer)
    message_id: Mapped[str] = mapped_column(String(60))
    body: Mapped[str] = mapped_column(Text)
    from_support: Mapped[bool] = mapped_column(Boolean, default=False, server_default="false")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=now)
    __table_args__ = (UniqueConstraint("user_id", "thread_id", "message_id", name="uq_chat_message"),)


class HostMessage(Base):
    """Tin nhắn giữa khách và chủ nhà về một chỗ ở."""
    __tablename__ = "host_messages"
    id: Mapped[int] = mapped_column(primary_key=True)
    listing_id: Mapped[int] = mapped_column(ForeignKey("listings.id", ondelete="CASCADE"), index=True)
    guest_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    sender_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"))
    message_id: Mapped[str] = mapped_column(String(60))
    body: Mapped[str] = mapped_column(Text)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=now)
    read_at: Mapped[datetime | None] = mapped_column(DateTime)            # người nhận đọc lúc nào
    __table_args__ = (UniqueConstraint("sender_id", "message_id", name="uq_host_message"),)


class HostRequest(Base):
    __tablename__ = "host_requests"
    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"))
    full_name: Mapped[str] = mapped_column(String(60))
    phone: Mapped[str] = mapped_column(String(15))
    address: Mapped[str] = mapped_column(String(120))
    description: Mapped[str] = mapped_column(String(300))
    status: Mapped[str] = mapped_column(String(10))
    reason: Mapped[str] = mapped_column(String(200), default="")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=now)
    reviewed_at: Mapped[datetime | None] = mapped_column(DateTime)
    reviewed_by: Mapped[int | None] = mapped_column(ForeignKey("users.id"))
    __table_args__ = (CheckConstraint("status IN ('PENDING','APPROVED','REJECTED')", name="ck_req_status"),)


class BlockedDate(Base):
    __tablename__ = "blocked_dates"
    id: Mapped[int] = mapped_column(primary_key=True)
    listing_id: Mapped[int] = mapped_column(ForeignKey("listings.id", ondelete="CASCADE"), index=True)
    date_from: Mapped[date] = mapped_column(Date)
    date_to: Mapped[date] = mapped_column(Date)


class OtpCode(Base):
    __tablename__ = "otp_codes"
    id: Mapped[int] = mapped_column(primary_key=True)
    email: Mapped[str] = mapped_column(String(120), index=True)
    purpose: Mapped[str] = mapped_column(String(10))      # REGISTER / RESET
    code_hash: Mapped[str] = mapped_column(String(64))
    expires_at: Mapped[datetime] = mapped_column(DateTime)
    tries: Mapped[int] = mapped_column(Integer, default=0)
    used: Mapped[bool] = mapped_column(Boolean, default=False)


class PolicyClause(Base):
    """Điều khoản quy định chuẩn (Phase 2 — Hybrid pgvector + Keyword)."""
    __tablename__ = "policy_clauses"
    id: Mapped[int] = mapped_column(primary_key=True)
    clause_id: Mapped[str] = mapped_column(String(40), unique=True, index=True)
    category: Mapped[str] = mapped_column(String(30), index=True)
    scope: Mapped[str] = mapped_column(String(16), default="GLOBAL")
    listing_id: Mapped[int | None] = mapped_column(ForeignKey("listings.id", ondelete="CASCADE"), index=True)
    version: Mapped[str] = mapped_column(String(20), default="v1.0")
    title: Mapped[str] = mapped_column(String(150))
    keywords: Mapped[str] = mapped_column(Text, default="")
    exact_text: Mapped[str] = mapped_column(Text)
    embedding: Mapped[list[float] | None] = mapped_column(Vector(768), nullable=True)
    active: Mapped[bool] = mapped_column(Boolean, default=True)
    __table_args__ = (CheckConstraint("scope IN ('GLOBAL','LISTING')", name="ck_policy_scope"),)


# Chặn trùng ngày ngay ở mức CSDL: hai đơn chưa huỷ của cùng chỗ ở không được chồng khoảng ngày
EXTRA_DDL = [
    "CREATE EXTENSION IF NOT EXISTS btree_gist",
    """ALTER TABLE bookings ADD CONSTRAINT ex_booking_no_overlap
       EXCLUDE USING gist (listing_id WITH =, daterange(check_in, check_out) WITH &&)
       WHERE (status <> 'CANCELLED')""",
]
