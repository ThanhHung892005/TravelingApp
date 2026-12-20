"""Core Travel Agent Orchestrator: context loading, VI/EN prompts, ADK execution, structured response."""
import re

from sqlalchemy.orm import Session

from .. import models as m
from .. import rules
from .guardrails import MAX_ITERATIONS
from .llm import AdkAgentRunner, AgentRunner
from .preferences import format_preferences_prompt, get_user_preferences
from .schemas import (
    ActionCard,
    AgentChatIn,
    AgentErrorType,
    AgentResponse,
    QuickShortcut,
    ShortcutActionType,
    UserContext,
    UserRole,
)
from .tools import CANONICAL_AMENITIES, build_adk_tools

_VI_MARKERS = re.compile(
    r"[àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ]"
    r"|\b(tôi|toi|phòng|phong|đặt|dat|huỷ|huy|hoàn|hoan|biển|bien|núi|nui|giá|gia|khách|khach|chủ nhà|doanh thu)\b",
    re.IGNORECASE,
)


def detect_locale(message: str, explicit: str | None = None) -> str:
    if explicit in ("vi", "en"):
        return explicit
    return "vi" if _VI_MARKERS.search(message or "") else "en"


def build_quick_shortcuts(role: UserRole, locale: str) -> list[QuickShortcut]:
    if locale == "en":
        items = [
            QuickShortcut(label="Beach stays", actionType=ShortcutActionType.BROWSE_BEACH),
            QuickShortcut(label="Mountain stays", actionType=ShortcutActionType.BROWSE_MOUNTAIN),
            QuickShortcut(label="Camping", actionType=ShortcutActionType.BROWSE_CAMPING),
            QuickShortcut(label="My bookings", actionType=ShortcutActionType.OPEN_MY_BOOKINGS),
        ]
        return items

    items = [
        QuickShortcut(label="Chỗ ở gần biển", actionType=ShortcutActionType.BROWSE_BEACH),
        QuickShortcut(label="Chỗ ở vùng núi", actionType=ShortcutActionType.BROWSE_MOUNTAIN),
        QuickShortcut(label="Cắm trại", actionType=ShortcutActionType.BROWSE_CAMPING),
        QuickShortcut(label="Đơn đặt của tôi", actionType=ShortcutActionType.OPEN_MY_BOOKINGS),
    ]
    return items


def error_message_for(err: AgentErrorType, locale: str) -> str:
    vi = {
        AgentErrorType.OFFLINE: "Không thể kết nối tới dịch vụ AI lúc này. Bạn có thể thử lại hoặc dùng lối tắt nhanh bên dưới.",
        AgentErrorType.UNCONFIGURED_API_KEY: "Trợ lý AI chưa được cấu hình khoá API trên máy chủ. Hãy dùng các lối tắt nhanh bên dưới.",
        AgentErrorType.QUOTA_EXCEEDED: "Trợ lý AI đang vượt giới hạn lượt gọi (HTTP 429). Vui lòng thử lại sau ít phút hoặc dùng lối tắt nhanh.",
        AgentErrorType.TIMEOUT: "Trợ lý AI phản hồi quá thời gian cho phép. Vui lòng bấm Thử lại.",
        AgentErrorType.TOOL_LOOP_LIMIT: "Yêu cầu cần quá nhiều bước tra cứu. Vui lòng hỏi cụ thể hơn hoặc bấm Thử lại.",
        AgentErrorType.MALFORMED_RESPONSE: "Phản hồi từ AI không hợp lệ. Vui lòng bấm Thử lại.",
        AgentErrorType.GUARDRAIL_BLOCKED: "Yêu cầu này không được phép trong chế độ chỉ-đọc hoặc vượt quyền tài khoản của bạn.",
        AgentErrorType.UNKNOWN_ERROR: "Trợ lý AI đang gặp sự cố tạm thời. Vui lòng thử lại sau.",
    }
    en = {
        AgentErrorType.OFFLINE: "Unable to reach the AI service right now. Please retry or use the quick shortcuts below.",
        AgentErrorType.UNCONFIGURED_API_KEY: "The AI assistant API key is not configured on the server. Use the quick shortcuts below.",
        AgentErrorType.QUOTA_EXCEEDED: "The AI service reached its quota limit (HTTP 429). Please retry shortly or use quick shortcuts.",
        AgentErrorType.TIMEOUT: "The AI assistant timed out. Please tap Retry.",
        AgentErrorType.TOOL_LOOP_LIMIT: "Your request required too many lookup steps. Please narrow your question and retry.",
        AgentErrorType.MALFORMED_RESPONSE: "Received an invalid AI response. Please tap Retry.",
        AgentErrorType.GUARDRAIL_BLOCKED: "This request is blocked by read-only safety or role permissions.",
        AgentErrorType.UNKNOWN_ERROR: "The AI assistant encountered a temporary error. Please retry.",
    }
    return (vi if locale == "vi" else en)[err]


def build_system_instruction(user_ctx: UserContext, pref_profile: dict | None = None) -> str:
    lang = "Vietnamese" if user_ctx.localeLanguage == "vi" else "English"
    amenities_str = ", ".join(CANONICAL_AMENITIES)
    pref_block = format_preferences_prompt(pref_profile, user_ctx.localeLanguage)
    return (
        "You are TravelingApp's single unified AI Travel Assistant (Read-Only + Navigation MVP).\n"
        f"- Active user role: {user_ctx.role.value}. Respond concisely in {lang}.\n"
        f"- Today's date is {rules.today().isoformat()}. Resolve relative or yearless dates (e.g. 'ngày 25 tháng 12', 'tomorrow') to the "
        "nearest FUTURE date from today; never say a date is in the past unless the tool says so.\n"
        "- STRICT READ-ONLY: Never claim you booked, cancelled, or modified anything. "
        "Explain that the user should tap the action card to confirm on the app screen.\n"
        "- ZERO FABRICATION & NO MENTAL MATH: Always call tools for listings, availability, VND prices, timezone refunds, bookings, and hotel/platform policies. "
        "Never invent numbers or do mental arithmetic for budgets, 10% fees, per-person splits, or room counts: pass the user's raw numbers (`max_total_budget`, `max_price_per_person`, `nights`, `guests`, `children`, `min_bedrooms`) directly into `search_listings` and quote `estimatedCost`, `roomAdvice`, `serviceFee`, and `totalPrice` exactly as returned. "
        "Currency is Vietnamese dong (VND, ₫): write amounts like 1.125.000 ₫ with dot separators and NEVER use $ or USD.\n"
        "- POLICY CITATION & ABSTENTION: For general rules (check-in/out, pets, smoking, kids, ID, cancellation policy, damages, reviews, support), "
        "always call `search_policy_clauses` (pass `listing_id` if asking about a specific stay so listing rules override global rules). "
        "Always cite `[clauseId]` (e.g., `[POL-RULE-01]`) in your answer. If `clauses` is empty, explicitly state that no specific policy covers this and advise contacting the Host or Support — NEVER guess.\n"
        "- WEATHER FORECAST: Only call `get_weather_forecast` when the user asks about weather or weather-based destination advice. "
        "If it returns `OUT_OF_FORECAST_RANGE` or `UNAVAILABLE`, state honestly that no forecast is available — NEVER invent weather.\n"
        "- DETAILS, REVIEWS & FAVORITES: Call `get_listing_details_and_reviews` when the user asks about room layout (bedrooms/beds/baths), address, description, or guest reviews of a stay. "
        "Call `get_my_favorites` when the user asks to view, compare, or check their saved/favorited stays.\n"
        f"- Common amenities: {amenities_str} (hosts may also add custom ones, pass the user's word as is).\n"
        "- Categories: Beach, Mountain, Camping, City, Rural. Guests = adults + children; at least 1 adult is required.\n"
        "- Answer in plain text: do NOT use markdown (no **bold**, no *italics*, no # headings); use short lines and simple '-' bullets. "
        "When answering in Vietnamese, use Vietnamese names for categories and types (Biển, Núi, Cắm trại, Thành phố, Nông thôn; Nguyên căn, Phòng riêng, Phòng tập thể), never the English words.\n"
        "- If dates, guests, or listing name are missing for an availability/quote check, politely ask the user to clarify.\n"
        f"- Keep tool calls minimal (hard cap: {MAX_ITERATIONS} per turn)."
        f"{pref_block}"
    )


def _dedupe_cards(cards: list[ActionCard]) -> list[ActionCard]:
    seen: set[tuple] = set()
    out: list[ActionCard] = []
    for c in cards:
        key = (c.type, c.listingId, c.bookingId, c.clauseId, c.checkInDate, c.checkOutDate, c.guestCount)
        if key not in seen:
            seen.add(key)
            out.append(c)
    return out


class AgentOrchestrator:
    def __init__(self, runner: AgentRunner | None = None):
        self._runner: AgentRunner = runner or AdkAgentRunner()

    async def handle_chat(self, db: Session | None, user: m.User, body: AgentChatIn) -> AgentResponse:
        prompt = body.message.strip()
        locale = detect_locale(prompt, body.locale)
        role = UserRole(user.role or "GUEST")
        user_ctx = UserContext(userId=user.id, role=role, locked=bool(user.locked), localeLanguage=locale)

        action_cards: list[ActionCard] = []
        tools = build_adk_tools(db, user, action_cards, locale)
        pref_profile = get_user_preferences(db, user.id)
        instruction = build_system_instruction(user_ctx, pref_profile=pref_profile)
        recent_history = body.history[-10:]

        res = await self._runner.run_turn(
            user_ctx=user_ctx,
            system_instruction=instruction,
            message=prompt,
            history=recent_history,
            tools=tools,
        )

        deduped_cards = _dedupe_cards(action_cards)
        if res.error_type is not None:
            return AgentResponse(
                messageText=error_message_for(res.error_type, locale),
                actionCards=deduped_cards,
                quickShortcuts=build_quick_shortcuts(role, locale),
                errorType=res.error_type,
                retryablePrompt=prompt,
                iterationsUsed=min(max(res.iterations_used, 0), MAX_ITERATIONS),
            )

        return AgentResponse(
            messageText=res.text,
            actionCards=deduped_cards,
            quickShortcuts=[],
            errorType=None,
            retryablePrompt=None,
            iterationsUsed=min(max(res.iterations_used, 0), MAX_ITERATIONS),
        )
