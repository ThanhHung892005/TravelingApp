"""Điểm vào FastAPI. Chạy: uvicorn app.main:app --host 0.0.0.0 --port 8000"""
import os
from contextlib import asynccontextmanager
from datetime import datetime, timezone

from fastapi import FastAPI
from fastapi.responses import JSONResponse
from sqlalchemy import inspect, select, text

from . import cache
from . import models as m
from .config import settings
from .db import Base, SessionLocal, engine
from .policy_seed import seed_policies
from .review_seed import seed_reviews
from .routers import agent, auth, guest, payments
from .seed import add_extra_listings, seed

@asynccontextmanager
async def lifespan(_app):
    # Trên Vercel (serverless) CSDL Neon đã khởi tạo sẵn: chạy init_db mỗi lần khởi động nguội mất gần 1 phút
    if settings.demo_expires_at is None and not os.environ.get("VERCEL"):
        init_db()
    yield
    cache.close_redis()


app = FastAPI(title="Traveling API", version="2.0", lifespan=lifespan)


@app.middleware("http")
async def hosted_demo(request, call_next):
    expires_at = settings.demo_expires_at
    if expires_at is not None:
        if datetime.now(timezone.utc) >= expires_at:
            return JSONResponse({"detail": "Bản dùng thử đã hết hạn."}, status_code=410,
                                headers={"Cache-Control": "no-store"})
        if request.url.path.rstrip("/") in {
            "/api/v1/auth/register", "/api/v1/auth/otp/send", "/api/v1/auth/reset", "/api/v1/auth/google",
        }:
            return JSONResponse({"detail": "Vui lòng dùng tài khoản được cấp để chấm thử."}, status_code=403)
    return await call_next(request)


for r in (auth.router, guest.router, agent.router, payments.router):
    app.include_router(r, prefix="/api/v1")


def init_db(with_seed: bool = True, demo_password: str | None = None):
    """Tạo bảng + ràng buộc chống trùng ngày + extension pgvector; nạp dữ liệu mẫu nếu CSDL trống."""
    with engine.begin() as c:
        c.execute(text("CREATE EXTENSION IF NOT EXISTS btree_gist"))
        c.execute(text("CREATE EXTENSION IF NOT EXISTS vector"))
    inspector_has = inspect(engine).has_table("users")
    Base.metadata.create_all(engine)
    if not inspector_has:
        with engine.begin() as c:
            for ddl in m.EXTRA_DDL[1:]:
                c.execute(text(ddl))
    migrate()
    if with_seed:
        with SessionLocal() as db:
            existing = db.scalar(select(m.User.id).limit(1))
            if existing is None:
                seed(db, demo_password=demo_password)
            elif demo_password is not None:
                raise RuntimeError("Use a separate empty PostgreSQL database for the hosted demo")
            host_id = db.scalar(select(m.User.id).where(m.User.email == "john@gmail.com"))
            if host_id is not None:
                db.execute(text("SELECT pg_advisory_xact_lock(hashtext('traveling-demo-catalog'))"))
                add_extra_listings(db, host_id)
                seed_reviews(db, host_id)
                db.commit()
            seed_policies(db)


# Cột thêm ở V2.1: CSDL dev cũ chưa có thì thêm vào (create_all không tự sửa bảng đã tồn tại)
MIGRATIONS = [
    "ALTER TABLE favorites ADD COLUMN IF NOT EXISTS created_at TIMESTAMP DEFAULT now()",
    "ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS from_support BOOLEAN NOT NULL DEFAULT FALSE",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS contact_email VARCHAR(120) DEFAULT ''",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar TEXT DEFAULT ''",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS needs_profile BOOLEAN DEFAULT FALSE",
    "ALTER TABLE listings ADD COLUMN IF NOT EXISTS max_adults INTEGER",
    "ALTER TABLE listings ADD COLUMN IF NOT EXISTS max_children INTEGER DEFAULT 0",
    "ALTER TABLE listings ALTER COLUMN amenities TYPE VARCHAR(500)",
    "ALTER TABLE listings ADD COLUMN IF NOT EXISTS gallery_images VARCHAR(200) DEFAULT ''",
    "ALTER TABLE listings ALTER COLUMN gallery_images TYPE TEXT",
    "ALTER TABLE listings ADD COLUMN IF NOT EXISTS address VARCHAR(200) DEFAULT ''",
    "ALTER TABLE listings ADD COLUMN IF NOT EXISTS coordinates VARCHAR(40) DEFAULT ''",
    "ALTER TABLE listings ADD COLUMN IF NOT EXISTS policy_version VARCHAR(30) DEFAULT 'local-demo-v1'",
    "ALTER TABLE listings ADD COLUMN IF NOT EXISTS policy_zone VARCHAR(40)",
    "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS nightly_rate INTEGER",
    "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS service_fee NUMERIC(12,2)",
    "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS payment_method VARCHAR(60)",
    "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS policy_version VARCHAR(30) DEFAULT 'local-demo-v1'",
    "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS policy_zone VARCHAR(40)",
    "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS device_policy_zone BOOLEAN DEFAULT TRUE",
    "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS request_key VARCHAR(60)",
    "ALTER TABLE bookings ADD COLUMN IF NOT EXISTS cancel_reason VARCHAR(200) DEFAULT ''",
    "ALTER TABLE notifications ADD COLUMN IF NOT EXISTS booking_id INTEGER",
    "ALTER TABLE notifications ADD COLUMN IF NOT EXISTS event_key VARCHAR(60)",
    "ALTER TABLE notifications ADD COLUMN IF NOT EXISTS read_at TIMESTAMP",
    "UPDATE users SET name='Khách Traveling' WHERE email='demo@gmail.com' AND name='Demo User'",
    "UPDATE notifications SET content='Tài khoản của bạn đã sẵn sàng. Hãy khám phá các chỗ ở!' "
    "WHERE title='Chào mừng đến với Traveling' AND content='Tài khoản demo đã sẵn sàng. Hãy thử đặt phòng!' "
    "AND user_id IN (SELECT id FROM users WHERE email='demo@gmail.com')",
    "UPDATE chat_messages SET body='Bạn có thể chọn chuyển khoản ngân hàng hoặc MoMo khi đặt chỗ. "
    "Xác nhận đặt chỗ không trừ tiền. Phiếu đặt chỗ nằm trong chi tiết đơn.' "
    "WHERE from_support IS TRUE AND body='Bản demo chỉ dùng thẻ mẫu và không trừ tiền thật. "
    "Biên lai nằm trong chi tiết đơn đặt chỗ.'",
    "UPDATE chat_messages SET body='Mình chưa trả lời được câu này. "
    "Bạn có thể nhắn cho chủ nhà để được hỗ trợ.' "
    "WHERE from_support IS TRUE AND body='Mình chưa trả lời được câu này. Trợ lý AI đang được phát triển; "
    "bạn có thể hỏi chủ nhà ở ô Chủ nhà.'",
    "CREATE UNIQUE INDEX IF NOT EXISTS uq_booking_request ON bookings (user_id, request_key)",
    "UPDATE listings SET policy_version='local-bali-demo-v2', policy_zone='Asia/Makassar' "
    "WHERE name='Nhà trên cây Balian' AND policy_zone IS NULL",
    "CREATE INDEX IF NOT EXISTS ix_policy_embedding ON policy_clauses USING hnsw (embedding vector_cosine_ops)",
]


def migrate():
    with engine.begin() as c:
        for ddl in MIGRATIONS:
            c.execute(text(ddl))


@app.get("/health")
def health():
    return {"ok": True, "redis": cache.redis_status()}
