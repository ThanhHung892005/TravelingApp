"""Dev-only factory for running TravelingApp's Core Travel Agent in Google ADK Web UI (`adk web`)."""
from __future__ import annotations

import os
import sys
from pathlib import Path
from typing import Any

# Ensure TravelingApp/backend is importable when `adk web` loads adk_dev/*
_BACKEND_DIR = Path(__file__).resolve().parent.parent
if str(_BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(_BACKEND_DIR))

from google.adk.agents import LlmAgent  # noqa: E402
from sqlalchemy import select  # noqa: E402

from app import models as m  # noqa: E402
from app.agent.guardrails import GuardrailGate  # noqa: E402
from app.agent.orchestrator import build_system_instruction  # noqa: E402
from app.agent.schemas import ActionCard, UserContext, UserRole  # noqa: E402
from app.agent.tools import (  # noqa: E402
    tool_calculate_refund_preview,
    tool_check_availability_and_quote,
    tool_get_host_summary,
    tool_get_my_bookings,
    tool_search_listings,
    tool_search_policy_clauses,
)
from app.config import settings  # noqa: E402
from app.db import SessionLocal  # noqa: E402


def _ensure_api_key() -> None:
    key = (settings.gemini_api_key or "").strip()
    if key and not os.environ.get("GOOGLE_API_KEY"):
        os.environ["GOOGLE_API_KEY"] = key


def _load_user_meta(email: str) -> tuple[int, UserRole, bool]:
    with SessionLocal() as db:
        u = db.scalar(select(m.User).where(m.User.email == email))
        if not u:
            raise RuntimeError(f"Demo user '{email}' not found in PostgreSQL. Run FastAPI/init_db() first.")
        return u.id, UserRole(u.role or "GUEST"), bool(u.locked)


def build_dev_agent(name: str, user_email: str) -> LlmAgent:
    """Create a static `root_agent` bound to a demo PostgreSQL user for `adk web` testing."""
    _ensure_api_key()
    user_id, role, locked = _load_user_meta(user_email)
    model_name = (settings.gemini_model or "gemini-3.5-flash-lite").strip()

    user_ctx = UserContext(userId=user_id, role=role, locked=locked, localeLanguage="vi")
    instruction = build_system_instruction(user_ctx)

    def _run_with_db(fn):
        with SessionLocal() as db:
            u = db.get(m.User, user_id)
            cards: list[ActionCard] = []
            result = fn(db, u, cards)
            if cards:
                result = dict(result)
                result["_actionCards"] = [c.model_dump() for c in cards]
            return result

    def search_listings(
        location: str = "",
        query: str = "",
        category: str = "",
        listing_type: str = "",
        guests: int = 0,
        check_in: str = "",
        check_out: str = "",
        amenities: list[str] | None = None,
        max_price: int = 0,
        sort: str = "rating_desc",
        limit: int = 5,
    ) -> dict:
        """Search real accommodations in TravelingApp catalog by location, category (Beach/Mountain/Camping), guests, dates, amenities, USD max_price, and sort."""
        return _run_with_db(
            lambda db, _u, cards: tool_search_listings(
                db,
                action_cards=cards,
                location=location,
                query=query,
                category=category,
                type_=listing_type,
                guests=guests,
                check_in=check_in,
                check_out=check_out,
                amenities=amenities,
                max_price=max_price,
                sort=sort,
                limit=limit,
            )
        )

    def check_availability_and_quote(
        listing_id: int,
        check_in: str,
        check_out: str,
        guests: int,
    ) -> dict:
        """Check date availability and compute exact USD price breakdown (price * nights + $10) for a listing."""
        return _run_with_db(
            lambda db, u, cards: tool_check_availability_and_quote(
                db,
                u,
                action_cards=cards,
                listing_id=listing_id,
                check_in=check_in,
                check_out=check_out,
                guests=guests,
            )
        )

    def get_my_bookings(status: str = "ALL", limit: int = 10) -> dict:
        """List bookings belonging to the signed-in user filtered by status: PAID, COMPLETED, CANCELLED, or ALL."""
        return _run_with_db(
            lambda db, u, cards: tool_get_my_bookings(
                db,
                u,
                action_cards=cards,
                status=status,
                limit=limit,
            )
        )

    def calculate_refund_preview(booking_id: int) -> dict:
        """Estimate the exact cancellation refund for one of the signed-in user's bookings using timezone-aware policy rules without mutating the booking."""
        return _run_with_db(
            lambda db, u, cards: tool_calculate_refund_preview(
                db,
                u,
                action_cards=cards,
                booking_id=booking_id,
            )
        )

    def get_host_summary(listing_id: int | None = None) -> dict:
        """HOST-ONLY: Retrieve bookings, monthly revenue, and guest review summaries scoped strictly to listings owned by the signed-in HOST."""
        return _run_with_db(
            lambda db, u, cards: tool_get_host_summary(
                db,
                u,
                action_cards=cards,
                listing_id=listing_id,
            )
        )

    def search_policy_clauses(
        query: str,
        category: str = "",
        listing_id: int = 0,
        limit: int = 3,
    ) -> dict:
        """Search authoritative TravelingApp hotel/platform policy clauses (check-in/out, pets, smoking, kids, ID, cancellation rules, damage, reviews, support). Pass listing_id when asking about a specific stay."""
        return _run_with_db(
            lambda db, _u, cards: tool_search_policy_clauses(
                db,
                action_cards=cards,
                query=query,
                category=category,
                listing_id=listing_id,
                limit=limit,
            )
        )

    def before_agent_cb(callback_context: Any) -> None:
        # Reset per-turn guardrail state for each new user message in `adk web`
        state = callback_context.state
        state["user_id"] = user_id
        state["role"] = role.value
        state["locked"] = locked
        state["iterations"] = 0
        state["guardrail_blocked"] = None
        return None

    def before_tool_cb(tool: Any, args: dict[str, Any], tool_context: Any) -> dict | None:
        state = tool_context.state
        state.setdefault("user_id", user_id)
        state.setdefault("role", role.value)
        state.setdefault("locked", locked)
        state.setdefault("iterations", 0)
        return GuardrailGate.adk_before_tool_callback(tool, args, tool_context)

    return LlmAgent(
        name=name,
        model=model_name,
        instruction=instruction,
        tools=[
            search_listings,
            check_availability_and_quote,
            get_my_bookings,
            calculate_refund_preview,
            get_host_summary,
            search_policy_clauses,
        ],
        before_agent_callback=before_agent_cb,
        before_tool_callback=before_tool_cb,
    )
