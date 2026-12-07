"""Admin: duyệt đơn chủ nhà, khoá/mở khoá tài khoản."""
from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import models as m
from .. import services
from ..db import get_db
from ..deps import request_json, require_role, user_json

router = APIRouter(prefix="/admin", tags=["admin"])
admin_only = require_role("ADMIN")


@router.get("/host-requests")
def pending(u: m.User = Depends(admin_only), db: Session = Depends(get_db)):
    rows = db.execute(select(m.HostRequest, m.User.email).join(m.User, m.User.id == m.HostRequest.user_id)
                      .where(m.HostRequest.status == "PENDING").order_by(m.HostRequest.id)).all()
    return [request_json(r, e) for r, e in rows]


@router.post("/host-requests/{request_id}/approve")
def approve(request_id: int, u: m.User = Depends(admin_only), db: Session = Depends(get_db)):
    services.review_request(db, u, request_id, True)
    return {"ok": True}


class RejectIn(BaseModel):
    reason: str


@router.post("/host-requests/{request_id}/reject")
def reject(request_id: int, body: RejectIn, u: m.User = Depends(admin_only), db: Session = Depends(get_db)):
    services.review_request(db, u, request_id, False, body.reason)
    return {"ok": True}


@router.get("/users")
def users(u: m.User = Depends(admin_only), db: Session = Depends(get_db)):
    return [user_json(x) for x in db.scalars(select(m.User).where(m.User.role != "ADMIN").order_by(m.User.id))]


class LockIn(BaseModel):
    locked: bool


@router.put("/users/{user_id}/lock")
def lock(user_id: int, body: LockIn, u: m.User = Depends(admin_only), db: Session = Depends(get_db)):
    services.set_locked(db, user_id, body.locked)
    return {"ok": True}
