"""Google ADK AgentRunner (production) and MockAgentRunner (pytest — zero live LLM calls)."""
import asyncio
import os
import uuid
from dataclasses import dataclass, field
from typing import Callable, Protocol

from ..config import settings
from .guardrails import GuardrailGate
from .schemas import AgentErrorType, HistoryTurn, UserContext

TURN_TIMEOUT_SECONDS = 25.0   # mặc định; chạy thật lấy từ settings.agent_timeout_seconds


@dataclass
class RunnerResult:
    text: str = ""
    iterations_used: int = 0
    error_type: AgentErrorType | None = None
    guardrail_blocked: str | None = None


class AgentRunner(Protocol):
    async def run_turn(
        self,
        *,
        user_ctx: UserContext,
        system_instruction: str,
        message: str,
        history: list[HistoryTurn],
        tools: list[Callable],
    ) -> RunnerResult:
        ...


def _classify_exception(exc: Exception) -> AgentErrorType:
    name = type(exc).__name__.lower()
    msg = str(exc).lower()
    if isinstance(exc, asyncio.TimeoutError) or "timeout" in name or "timed out" in msg:
        return AgentErrorType.TIMEOUT
    if "429" in msg or "resourceexhausted" in name or "quota" in msg or "rate limit" in msg:
        return AgentErrorType.QUOTA_EXCEEDED
    if "401" in msg or "403" in msg or "api key" in msg or "permissiondenied" in name or "unauthenticated" in name:
        return AgentErrorType.UNCONFIGURED_API_KEY
    if "connect" in name or "network" in msg or "dns" in msg or "unreachable" in msg:
        return AgentErrorType.OFFLINE
    return AgentErrorType.UNKNOWN_ERROR


class AdkAgentRunner:
    """Production runner powered by Google ADK (LlmAgent + Runner + InMemorySessionService)."""

    def __init__(self, api_key: str | None = None, model: str | None = None, timeout_seconds: float | None = None):
        self._api_key = api_key
        self._model = model
        self._timeout = timeout_seconds if timeout_seconds is not None else settings.agent_timeout_seconds

    async def run_turn(
        self,
        *,
        user_ctx: UserContext,
        system_instruction: str,
        message: str,
        history: list[HistoryTurn],
        tools: list[Callable],
    ) -> RunnerResult:
        api_key = (self._api_key if self._api_key is not None else settings.gemini_api_key).strip()
        if not api_key:
            return RunnerResult(error_type=AgentErrorType.UNCONFIGURED_API_KEY)

        # Google ADK đọc GOOGLE_API_KEY từ biến môi trường; chỉ ghi khi đổi để nhiều yêu cầu song song không giẫm nhau
        if os.environ.get("GOOGLE_API_KEY") != api_key:
            os.environ["GOOGLE_API_KEY"] = api_key
        model_name = (self._model or settings.gemini_model or "gemini-3.5-flash-lite").strip()

        try:
            from google.adk.agents import LlmAgent
            from google.adk.runners import Runner
            from google.adk.sessions import InMemorySessionService
            from google.genai import types
        except Exception:
            return RunnerResult(error_type=AgentErrorType.UNKNOWN_ERROR)

        agent = LlmAgent(
            name="traveling_core_agent",
            model=model_name,
            instruction=system_instruction,
            tools=tools,
            before_tool_callback=GuardrailGate.adk_before_tool_callback,
        )
        session_service = InMemorySessionService()
        app_name = "traveling_app"
        user_id_str = str(user_ctx.userId)
        session_id = uuid.uuid4().hex
        initial_state = {
            "user_id": user_ctx.userId,
            "role": user_ctx.role.value,
            "locked": user_ctx.locked,
            "locale": user_ctx.localeLanguage,
            "iterations": 0,
        }
        await session_service.create_session(
            app_name=app_name,
            user_id=user_id_str,
            session_id=session_id,
            state=initial_state,
        )

        # Build compact prompt including recent sliding-window history (stateless per request)
        prompt_parts: list[str] = []
        if history:
            lines = [f"{'User' if h.sender == 'USER' else 'Assistant'}: {h.text}" for h in history[-10:]]
            prompt_parts.append("Recent conversation context:\n" + "\n".join(lines))
        prompt_parts.append(f"Current user message:\n{message}")
        full_prompt = "\n\n".join(prompt_parts)

        runner = Runner(agent=agent, app_name=app_name, session_service=session_service)
        content = types.Content(role="user", parts=[types.Part.from_text(text=full_prompt)])

        async def _collect() -> str:
            final_chunks: list[str] = []
            async for event in runner.run_async(user_id=user_id_str, session_id=session_id, new_message=content):
                if getattr(event, "content", None) and getattr(event.content, "parts", None):
                    for part in event.content.parts:
                        txt = getattr(part, "text", None)
                        if txt and event.is_final_response():
                            final_chunks.append(txt)
            return "\n".join(final_chunks).strip()

        try:
            text = await asyncio.wait_for(_collect(), timeout=self._timeout)
        except Exception as exc:
            return RunnerResult(error_type=_classify_exception(exc))

        sess = await session_service.get_session(app_name=app_name, user_id=user_id_str, session_id=session_id)
        st = sess.state if sess else initial_state
        iterations = min(int(st.get("iterations", 0)), 4)
        blocked = st.get("guardrail_blocked")

        if not text:
            return RunnerResult(
                iterations_used=iterations,
                error_type=AgentErrorType.TOOL_LOOP_LIMIT if blocked == "TOOL_LOOP_LIMIT" else AgentErrorType.MALFORMED_RESPONSE,
                guardrail_blocked=blocked,
            )
        return RunnerResult(text=text, iterations_used=iterations, guardrail_blocked=blocked)


@dataclass
class MockAgentRunner:
    """Deterministic test runner for pytest (zero live Gemini/ADK network calls)."""
    handler: Callable | None = None
    canned_result: RunnerResult | None = None
    recorded_calls: list[dict] = field(default_factory=list)

    async def run_turn(
        self,
        *,
        user_ctx: UserContext,
        system_instruction: str,
        message: str,
        history: list[HistoryTurn],
        tools: list[Callable],
    ) -> RunnerResult:
        self.recorded_calls.append({
            "user_ctx": user_ctx,
            "message": message,
            "history": list(history),
            "tool_names": [fn.__name__ for fn in tools],
        })
        if self.handler is not None:
            return self.handler(user_ctx=user_ctx, message=message, history=history, tools=tools)
        if self.canned_result is not None:
            return self.canned_result
        return RunnerResult(text="OK", iterations_used=0)
