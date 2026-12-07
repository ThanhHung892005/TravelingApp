"""Điểm vào FastAPI. Chạy: uvicorn app.main:app --host 0.0.0.0 --port 8000"""
from contextlib import asynccontextmanager

from fastapi import FastAPI
from sqlalchemy import select, text

from . import models as m
from .db import Base, SessionLocal, engine
from .routers import admin, auth, guest, host
from .seed import seed

@asynccontextmanager
async def lifespan(_app):
    init_db()
    yield


app = FastAPI(title="Traveling API", version="2.0", lifespan=lifespan)
for r in (auth.router, guest.router, host.router, admin.router):
    app.include_router(r, prefix="/api/v1")


def init_db(with_seed: bool = True):
    """Tạo bảng + ràng buộc chống trùng ngày; nạp dữ liệu mẫu nếu CSDL trống."""
    with engine.begin() as c:
        c.execute(text("CREATE EXTENSION IF NOT EXISTS btree_gist"))
    inspector_has = engine.dialect.has_table(engine.connect(), "users")
    Base.metadata.create_all(engine)
    if not inspector_has:
        with engine.begin() as c:
            for ddl in m.EXTRA_DDL[1:]:
                c.execute(text(ddl))
    if with_seed:
        with SessionLocal() as db:
            if db.scalar(select(m.User.id).limit(1)) is None:
                seed(db)


@app.get("/health")
def health():
    return {"ok": True}
