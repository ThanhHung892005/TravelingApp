"""Google ADK AgentRunner (production) and MockAgentRunner (pytest — zero live LLM calls)."""
import asyncio
import logging
import os
import time
import uuid
from dataclasses import dataclass, field
from typing import Callable, Protocol

from .. import cache
from ..config import settings
from .guardrails import GuardrailGate
from .schemas import AgentErrorType, HistoryTurn, UserContext

logger = logging.getLogger(__name__)

TURN_TIMEOUT_SECONDS = 25.0   # mặc định; chạy thật lấy từ settings.agent_timeout_seconds
_RETRYABLE_MODEL_ERRORS = frozenset({AgentErrorType.QUOTA_EXCEEDED, AgentErrorType.UNKNOWN_ERROR})
_RETRYABLE_KEY_ERRORS = frozenset({
    AgentErrorType.QUOTA_EXCEEDED,
    AgentErrorType.UNCONFIGURED_API_KEY,
    AgentErrorType.UNKNOWN_ERROR,
})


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

    def __init__(
        self,
        api_key: str | None = None,
        model: str | None = None,
        timeout_seconds: float | None = None,
        fallback_models: list[str] | None = None,
        fallback_api_keys: list[str] | None = None,
    ):
        self._api_key = api_key
        self._model = model
        self._timeout = timeout_seconds if timeout_seconds is not None else settings.agent_timeout_seconds
        self._fallback_models = fallback_models
        self._fallback_api_keys = fallback_api_keys

    def _candidate_keys(self) -> list[str]:
        if self._api_key is not None:
            raw = [self._api_key, *(self._fallback_api_keys or [])]
            out: list[str] = []
            for k in raw:
                cleaned = (k or "").strip()
                if cleaned and cleaned not in out:
                    out.append(cleaned)
            return out
        return settings.all_gemini_api_keys()

    def _candidate_models(self) -> list[str]:
        primary = (self._model or settings.gemini_model or "gemini-3.5-flash-lite").strip()
        if self._fallback_models is not None:
            raw_fallbacks = self._fallback_models
        else:
            raw_fallbacks = [x.strip() for x in (settings.gemini_fallback_models or "").split(",") if x.strip()]
        models: list[str] = []
        for m_name in [primary, *raw_fallbacks]:
            if m_name and m_name not in models:
                models.append(m_name)
        return models

    def _ordered_pairs(self, keys: list[str], models: list[str]) -> list[tuple[str, str]]:
        """Ưu tiên giữ model tốt nhất bằng cách xoay qua các key trước, sau đó mới chuyển model dự phòng.

        Tự động lọc bỏ các key / cặp (key, model) đang trong thời gian Redis cooldown.
        Nếu tất cả đều đang cooldown, vẫn thử lại cặp đầu tiên để tự hồi phục khi quota mở lại.
        """
        all_pairs = [(k, m_name) for m_name in models for k in keys]
        healthy = [
            (k, m_name) for k, m_name in all_pairs
            if not cache.is_in_cooldown(f"key:{cache.key_fingerprint(k)}")
            and not cache.is_in_cooldown(f"km:{cache.key_fingerprint(k)}:{m_name}")
        ]
        return healthy if healthy else all_pairs[:1]

    async def _run_with_model(
        self,
        *,
        model_name: str,
        user_ctx: UserContext,
        system_instruction: str,
        full_prompt: str,
        tools: list[Callable],
        timeout: float,
    ) -> RunnerResult:
        from google.adk.agents import LlmAgent
        from google.adk.runners import Runner
        from google.adk.sessions import InMemorySessionService
        from google.genai import types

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

        text = await asyncio.wait_for(_collect(), timeout=timeout)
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

    async def run_turn(
        self,
        *,
        user_ctx: UserContext,
        system_instruction: str,
        message: str,
        history: list[HistoryTurn],
        tools: list[Callable],
    ) -> RunnerResult:
        keys = self._candidate_keys()
        if not keys:
            return RunnerResult(error_type=AgentErrorType.UNCONFIGURED_API_KEY)

        # Build compact prompt including recent sliding-window history (stateless per request)
        prompt_parts: list[str] = []
        if history:
            lines = [f"{'User' if h.sender == 'USER' else 'Assistant'}: {h.text}" for h in history[-10:]]
            prompt_parts.append("Recent conversation context:\n" + "\n".join(lines))
        prompt_parts.append(f"Current user message:\n{message}")
        full_prompt = "\n\n".join(prompt_parts)

        models = self._candidate_models()
        pairs = self._ordered_pairs(keys, models)
        max_attempts = max(1, settings.gemini_max_attempts_per_turn)
        started = time.monotonic()
        deadline = started + self._timeout
        last_err = AgentErrorType.UNKNOWN_ERROR
        dead_key_fps: set[str] = set()
        attempts = 0

        for api_key, model_name in pairs:
            fp = cache.key_fingerprint(api_key)
            if fp in dead_key_fps:
                continue
            if attempts >= max_attempts:
                break
            remaining = deadline - time.monotonic()
            if remaining <= 0.5:
                logger.warning("ADK budget exhausted before trying key=%s model=%s elapsed_ms=%d",
                               fp, model_name, int((time.monotonic() - started) * 1000))
                return RunnerResult(error_type=AgentErrorType.TIMEOUT)
            attempts += 1
            if os.environ.get("GOOGLE_API_KEY") != api_key:
                os.environ["GOOGLE_API_KEY"] = api_key
            try:
                res = await self._run_with_model(
                    model_name=model_name,
                    user_ctx=user_ctx,
                    system_instruction=system_instruction,
                    full_prompt=full_prompt,
                    tools=tools,
                    timeout=remaining,
                )
                logger.info("ADK run_turn ok key=%s model=%s iterations=%d elapsed_ms=%d",
                            fp, model_name, res.iterations_used, int((time.monotonic() - started) * 1000))
                return res
            except Exception as exc:
                err = _classify_exception(exc)
                last_err = err
                if err == AgentErrorType.QUOTA_EXCEEDED:
                    cache.set_cooldown(f"km:{fp}:{model_name}", settings.gemini_quota_cooldown_seconds)
                elif err == AgentErrorType.UNCONFIGURED_API_KEY:
                    dead_key_fps.add(fp)
                    cache.set_cooldown(f"key:{fp}", settings.gemini_auth_cooldown_seconds)
                elif err == AgentErrorType.UNKNOWN_ERROR:
                    cache.set_cooldown(f"km:{fp}:{model_name}", 30)

                logger.warning(
                    "ADK run_turn failed key=%s model=%s error=%s exc=%s elapsed_ms=%d",
                    fp, model_name, err.value, type(exc).__name__,
                    int((time.monotonic() - started) * 1000),
                )
                if err not in _RETRYABLE_KEY_ERRORS:
                    return RunnerResult(error_type=err)

        return RunnerResult(error_type=last_err)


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
