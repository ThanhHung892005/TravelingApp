"""Điểm vào FastAPI. Chạy: uvicorn app.main:app --host 0.0.0.0 --port 8000"""
from contextlib import asynccontextmanager

from fastapi import FastAPI
from sqlalchemy import select, text

from . import models as m
from .db import Base, SessionLocal, engine
from .policy_seed import seed_policies
from .routers import admin, agent, auth, chat, guest, host
from .seed import seed

@asynccontextmanager
async def lifespan(_app):
    init_db()
    yield


app = FastAPI(title="Traveling API", version="2.0", lifespan=lifespan)
for r in (auth.router, guest.router, host.router, admin.router, chat.router, agent.router):
    app.include_router(r, prefix="/api/v1")


def init_db(with_seed: bool = True):
    """Tạo bảng + ràng buộc chống trùng ngày + extension pgvector; nạp dữ liệu mẫu nếu CSDL trống."""
    with engine.begin() as c:
        c.execute(text("CREATE EXTENSION IF NOT EXISTS btree_gist"))
        c.execute(text("CREATE EXTENSION IF NOT EXISTS vector"))
    inspector_has = engine.dialect.has_table(engine.connect(), "users")
    Base.metadata.create_all(engine)
    if not inspector_has:
        with engine.begin() as c:
            for ddl in m.EXTRA_DDL[1:]:
                c.execute(text(ddl))
    migrate()
    if with_seed:
        with SessionLocal() as db:
            if db.scalar(select(m.User.id).limit(1)) is None:
                seed(db)
            seed_policies(db)


# Cột thêm ở V2.1: CSDL dev cũ chưa có thì thêm vào (create_all không tự sửa bảng đã tồn tại)
MIGRATIONS = [
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS contact_email VARCHAR(120) DEFAULT ''",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar TEXT DEFAULT ''",
    "ALTER TABLE users ADD COLUMN IF NOT EXISTS demo_mobile VARCHAR(16)",
    "ALTER TABLE listings ADD COLUMN IF NOT EXISTS gallery_images VARCHAR(200) DEFAULT ''",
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
    "CREATE UNIQUE INDEX IF NOT EXISTS uq_booking_request ON bookings (user_id, request_key)",
    "CREATE UNIQUE INDEX IF NOT EXISTS ix_users_demo_mobile ON users (demo_mobile)",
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
    return {"ok": True}
