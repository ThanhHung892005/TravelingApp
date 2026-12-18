"""Deterministic GuardrailGate: Read-Only 5-tool allowlist, JWT RBAC, and iteration bounds."""
from dataclasses import dataclass
from typing import Any

from .schemas import UserRole

MAX_ITERATIONS = 4

GUEST_TOOLS: frozenset[str] = frozenset({
    "search_listings",
    "check_availability_and_quote",
    "get_my_bookings",
    "calculate_refund_preview",
    "search_policy_clauses",
})

HOST_ONLY_TOOLS: frozenset[str] = frozenset({
    "get_host_summary",
})

ALLOWED_READ_ONLY_TOOLS: frozenset[str] = GUEST_TOOLS | HOST_ONLY_TOOLS


@dataclass(frozen=True)
class GuardrailDecision:
    allowed: bool
    reason_code: str
    message: str = ""


class GuardrailGate:
    """Enforces DR-01 (RBAC), DR-05 (MAX_ITERATIONS=4), and DR-06 (Read-Only)."""

    @staticmethod
    def allowed_tools_for_role(role: UserRole | str) -> frozenset[str]:
        r = role.value if isinstance(role, UserRole) else str(role)
        if r == UserRole.HOST.value:
            return ALLOWED_READ_ONLY_TOOLS
        if r == UserRole.GUEST.value:
            return GUEST_TOOLS
        return frozenset()

    @classmethod
    def check_tool_call(
        cls,
        *,
        tool_name: str,
        role: UserRole | str,
        locked: bool,
        iterations_used: int,
    ) -> GuardrailDecision:
        if locked:
            return GuardrailDecision(False, "ACCOUNT_LOCKED", "Tài khoản đã bị khoá.")
        r = role.value if isinstance(role, UserRole) else str(role)
        if r == UserRole.ADMIN.value:
            return GuardrailDecision(False, "ADMIN_FORBIDDEN", "Trợ lý đặt phòng không dành cho tài khoản Admin.")
        if tool_name not in ALLOWED_READ_ONLY_TOOLS:
            return GuardrailDecision(
                False,
                "WRITE_OR_UNKNOWN_TOOL_BLOCKED",
                "Trợ lý chỉ hoạt động ở chế độ chỉ-đọc và không thể tự ý đặt phòng, huỷ đơn hay sửa dữ liệu.",
            )
        if tool_name in HOST_ONLY_TOOLS and r != UserRole.HOST.value:
            return GuardrailDecision(
                False,
                "HOST_ROLE_REQUIRED",
                "Thống kê chủ nhà chỉ dành cho tài khoản có vai trò Chủ nhà (HOST).",
            )
        if iterations_used >= MAX_ITERATIONS:
            return GuardrailDecision(
                False,
                "TOOL_LOOP_LIMIT",
                "Đã đạt giới hạn số bước tra cứu trong một lượt hỏi.",
            )
        return GuardrailDecision(True, "ALLOWED")

    @classmethod
    def adk_before_tool_callback(cls, tool: Any, args: dict[str, Any], tool_context: Any) -> dict | None:
        """Google ADK before_tool_callback hook: returning a dict short-circuits the tool call."""
        state = tool_context.state
        decision = cls.check_tool_call(
            tool_name=getattr(tool, "name", str(tool)),
            role=state.get("role", ""),
            locked=bool(state.get("locked", False)),
            iterations_used=int(state.get("iterations", 0)),
        )
        if not decision.allowed:
            state["guardrail_blocked"] = decision.reason_code
            return {"error": decision.reason_code, "message": decision.message}
        state["iterations"] = int(state.get("iterations", 0)) + 1
        return None
