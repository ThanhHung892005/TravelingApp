"""Trò chuyện hỗ trợ (demo): tin nhắn lưu trên server theo từng tài khoản."""
from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from .. import chatbot
from .. import models as m
from ..db import get_db
from ..deps import current_user, fail, fmt_dt

router = APIRouter(prefix="/chat", tags=["chat"])

def _thread_ok(db: Session, u: m.User, thread_id: int) -> bool:
    """Luồng 0 là hỗ trợ chung; còn lại phải là đơn của chính người dùng."""
    if thread_id == 0:
        return True
    return db.scalar(select(m.Booking.id).where(m.Booking.id == thread_id, m.Booking.user_id == u.id)) is not None


@router.get("/threads")
def threads(u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    last = (select(func.max(m.ChatMessage.id)).where(m.ChatMessage.user_id == u.id)
            .group_by(m.ChatMessage.thread_id))
    rows = db.execute(select(m.ChatMessage, m.Listing.name)
                      .outerjoin(m.Booking, (m.Booking.id == m.ChatMessage.thread_id) & (m.Booking.user_id == u.id))
                      .outerjoin(m.Listing, m.Listing.id == m.Booking.listing_id)
                      .where(m.ChatMessage.id.in_(last)).order_by(m.ChatMessage.id.desc())).all()
    out, general = [], False
    for msg, name in rows:
        if msg.thread_id != 0 and name is None:
            continue
        general = general or msg.thread_id == 0
        out.append({"bookingId": msg.thread_id, "stayName": name or "", "preview": msg.body[:90], "fromSupport": msg.from_support,
                    "time": fmt_dt(msg.created_at)})
    return {"threads": out, "hasGeneral": general}


@router.get("/{thread_id}")
def messages(thread_id: int, before: int = 0, size: int = 21, u: m.User = Depends(current_user),
             db: Session = Depends(get_db)):
    """Tin mới nhất trước. before = id tin cũ nhất đang hiện (0 = từ đầu)."""
    if not _thread_ok(db, u, thread_id):
        fail(404, "Không có cuộc trò chuyện này")
    q = select(m.ChatMessage).where(m.ChatMessage.user_id == u.id, m.ChatMessage.thread_id == thread_id)
    if before > 0:
        q = q.where(m.ChatMessage.id < before)
    rows = db.scalars(q.order_by(m.ChatMessage.id.desc()).limit(max(1, min(size, 100)))).all()
    return [{"id": r.id, "text": r.body, "time": fmt_dt(r.created_at), "fromSupport": r.from_support}
            for r in rows]


class MessageIn(BaseModel):
    messageId: str
    text: str


@router.post("/{thread_id}")
def send(thread_id: int, body: MessageIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    text = body.text.strip()
    if not _thread_ok(db, u, thread_id):
        fail(404, "Không có cuộc trò chuyện này")
    if not text or len(text) > 2000 or not body.messageId or len(body.messageId) > 60:
        fail(400, "Tin nhắn không hợp lệ")
    exists_ = db.scalar(select(m.ChatMessage.id).where(m.ChatMessage.user_id == u.id,
                                                       m.ChatMessage.thread_id == thread_id,
                                                       m.ChatMessage.message_id == body.messageId))
    if exists_ is None:                      # gửi lại cùng messageId thì coi như đã lưu
        db.add(m.ChatMessage(user_id=u.id, thread_id=thread_id, message_id=body.messageId, body=text))
        db.flush()                           # tin của khách phải có id trước câu trả lời
        db.add(m.ChatMessage(user_id=u.id, thread_id=thread_id, message_id=("r:" + body.messageId)[:60],
                             body=chatbot.reply(text), from_support=True))
        db.commit()
    return {"ok": True}
