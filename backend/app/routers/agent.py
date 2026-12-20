"""AI Travel Agent endpoint: POST /api/v1/agent/chat (authenticated via Bearer JWT)."""
import asyncio
from types import SimpleNamespace

from fastapi import APIRouter, Depends
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import models as m
from ..config import settings
from ..db import get_db
from ..deps import current_user, fail
from ..agent import ratelimit
from ..agent.llm import AgentRunner
from ..agent.orchestrator import AgentOrchestrator
from ..agent.schemas import AgentChatIn, AgentResponse, PolicyClauseOut

router = APIRouter(prefix="/agent", tags=["agent"])

# Overridable dependency for pytest (inject MockAgentRunner with zero live LLM calls)
_runner_override: AgentRunner | None = None


def set_runner_override(runner: AgentRunner | None) -> None:
    global _runner_override
    _runner_override = runner


def get_orchestrator() -> AgentOrchestrator:
    return AgentOrchestrator(runner=_runner_override)


# Hàm thường (def), FastAPI chạy trong luồng riêng: truy vấn DB và gọi Gemini chờ lâu không làm đứng cả server.
@router.post("/chat", response_model=AgentResponse)
def agent_chat(
    body: AgentChatIn,
    u: m.User = Depends(current_user),
    db: Session = Depends(get_db),
    orchestrator: AgentOrchestrator = Depends(get_orchestrator),
) -> AgentResponse:
    if u.role == "ADMIN":
        fail(403, "Trợ lý đặt phòng chỉ dành cho Khách")
    if not body.message.strip():
        fail(400, "Tin nhắn không được để trống")
    if not ratelimit.allow(u.id, settings.agent_per_minute, settings.agent_per_hour):
        fail(429, "Bạn gửi tin nhắn quá nhanh, vui lòng thử lại sau ít phút")
    # Trả kết nối DB về pool trước khi chờ Gemini (tối đa 25s); mỗi tool tự mở session ngắn khi cần
    user_snap = SimpleNamespace(id=u.id, role=u.role, locked=bool(u.locked))
    db.close()
    return asyncio.run(orchestrator.handle_chat(None, user_snap, body))


@router.get("/policies/{clause_id}", response_model=PolicyClauseOut)
def get_policy_clause(
    clause_id: str,
    _u: m.User = Depends(current_user),
    db: Session = Depends(get_db),
) -> PolicyClauseOut:
    """Read-only lookup of an authoritative policy clause by clause_id (for OPEN_POLICY ActionCard)."""
    cid = (clause_id or "").strip().upper()
    row = db.scalar(
        select(m.PolicyClause).where(m.PolicyClause.clause_id == cid, m.PolicyClause.active.is_(True))
    )
    if row is None:
        fail(404, "Không tìm thấy điều khoản quy định này")
    return PolicyClauseOut(
        clauseId=row.clause_id,
        title=row.title,
        category=row.category,
        scope=row.scope,
        listingId=row.listing_id,
        version=row.version,
        exactText=row.exact_text,
    )
