"""Pydantic wire & domain models for the AI Travel Agent (per data-model.md & agent-api-contract.md)."""
from enum import Enum
from typing import Literal

from pydantic import BaseModel, Field


class UserRole(str, Enum):
    GUEST = "GUEST"
    HOST = "HOST"
    ADMIN = "ADMIN"


class UserContext(BaseModel):
    """Resolved server-side from Bearer JWT via deps.current_user."""
    userId: int = Field(..., gt=0)
    role: UserRole
    locked: bool = False
    localeLanguage: Literal["vi", "en"] = "vi"


class ActionCardType(str, Enum):
    OPEN_DETAIL = "OPEN_DETAIL"
    OPEN_CONFIRM = "OPEN_CONFIRM"
    OPEN_BOOKINGS = "OPEN_BOOKINGS"
    OPEN_POLICY = "OPEN_POLICY"
    OPEN_HOST_REPORT = "OPEN_HOST_REPORT"


class ActionCard(BaseModel):
    type: ActionCardType
    title: str = Field(..., min_length=1)
    subtitle: str
    priceOrBadge: str
    image: str | None = None
    clauseId: str | None = None
    listingId: int = Field(default=0, ge=0)
    bookingId: int = Field(default=0, ge=0)
    checkInDate: str | None = None
    checkOutDate: str | None = None
    guestCount: int = Field(default=0, ge=0)
    childCount: int = Field(default=0, ge=0)   # trong số guestCount có bao nhiêu trẻ em


class PolicyClauseOut(BaseModel):
    clauseId: str
    title: str
    category: str
    scope: str
    listingId: int | None = None
    version: str
    exactText: str


class ShortcutActionType(str, Enum):
    BROWSE_BEACH = "BROWSE_BEACH"
    BROWSE_MOUNTAIN = "BROWSE_MOUNTAIN"
    BROWSE_CAMPING = "BROWSE_CAMPING"
    OPEN_MY_BOOKINGS = "OPEN_MY_BOOKINGS"
    OPEN_HOST_SUMMARY = "OPEN_HOST_SUMMARY"


class QuickShortcut(BaseModel):
    label: str = Field(..., min_length=1)
    actionType: ShortcutActionType


class AgentErrorType(str, Enum):
    OFFLINE = "OFFLINE"
    UNCONFIGURED_API_KEY = "UNCONFIGURED_API_KEY"
    QUOTA_EXCEEDED = "QUOTA_EXCEEDED"
    TIMEOUT = "TIMEOUT"
    TOOL_LOOP_LIMIT = "TOOL_LOOP_LIMIT"
    MALFORMED_RESPONSE = "MALFORMED_RESPONSE"
    GUARDRAIL_BLOCKED = "GUARDRAIL_BLOCKED"
    UNKNOWN_ERROR = "UNKNOWN_ERROR"


class HistoryTurn(BaseModel):
    sender: Literal["USER", "ASSISTANT"]
    text: str = Field(..., max_length=2000)


class AgentChatIn(BaseModel):
    message: str = Field(..., min_length=1, max_length=1000)
    locale: Literal["vi", "en"] | None = None
    history: list[HistoryTurn] = Field(default_factory=list)


class AgentResponse(BaseModel):
    messageText: str
    actionCards: list[ActionCard] = Field(default_factory=list)
    quickShortcuts: list[QuickShortcut] = Field(default_factory=list)
    errorType: AgentErrorType | None = None
    retryablePrompt: str | None = None
    iterationsUsed: int = Field(default=0, ge=0, le=4)
