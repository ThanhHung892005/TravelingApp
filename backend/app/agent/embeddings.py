"""Embedding protocol for Policy RAG: GeminiEmbedder (production) and MockEmbedder (pytest)."""
from __future__ import annotations

import hashlib
import math
import re
from typing import Protocol

from .. import cache
from .. import rules
from ..config import settings

EMBEDDING_DIM = 768
EMBED_TIMEOUT_SECONDS = 5.0

_TOKEN_RE = re.compile(r"[a-z0-9]+")


class Embedder(Protocol):
    def embed_document(self, text: str) -> list[float] | None:
        ...

    def embed_documents(self, texts: list[str]) -> list[list[float] | None]:
        ...

    def embed_query(self, text: str) -> list[float] | None:
        ...


class GeminiEmbedder:
    """Production embedder calling Gemini Embedding REST API (768-d, fast batch + fail-safe)."""

    def __init__(self, api_key: str | None = None, model: str | None = None):
        self._api_key = api_key
        self._model = model

    def _keys_and_model(self) -> tuple[list[str], str]:
        if self._api_key is not None:
            k = self._api_key.strip()
            keys = [k] if k else []
        else:
            keys = settings.all_gemini_api_keys()
        model_name = (self._model or settings.gemini_embedding_model or "gemini-embedding-001").strip()
        return keys, model_name

    def _embed_single(self, text: str, task_type: str) -> list[float] | None:
        keys, model_name = self._keys_and_model()
        cleaned = (text or "").strip()
        if not keys or not cleaned:
            return None
        digest = hashlib.sha256(cleaned.encode("utf-8")).hexdigest()
        cache_key = f"emb:{model_name}:{task_type}:{digest}"
        cached = cache.cache_get_json(cache_key)
        if isinstance(cached, list) and len(cached) == EMBEDDING_DIM:
            return [float(v) for v in cached]

        healthy = [
            k for k in keys
            if not cache.is_in_cooldown(f"key:{cache.key_fingerprint(k)}")
            and not cache.is_in_cooldown(f"emb:{cache.key_fingerprint(k)}")
        ]
        candidates = healthy if healthy else keys[:1]

        import httpx

        url = f"https://generativelanguage.googleapis.com/v1beta/models/{model_name}:embedContent"
        payload = {
            "model": f"models/{model_name}",
            "content": {"parts": [{"text": cleaned}]},
            "taskType": task_type,
            "outputDimensionality": EMBEDDING_DIM,
        }
        for key in candidates:
            fp = cache.key_fingerprint(key)
            try:
                resp = httpx.post(url, json=payload, headers={"x-goog-api-key": key}, timeout=EMBED_TIMEOUT_SECONDS)
                resp.raise_for_status()
                vals = resp.json().get("embedding", {}).get("values")
                if not vals or len(vals) != EMBEDDING_DIM:
                    return None
                vec = [float(v) for v in vals]
                cache.cache_set_json(cache_key, vec, 86400)
                return vec
            except httpx.HTTPStatusError as exc:
                code = exc.response.status_code if exc.response is not None else 0
                if code == 429:
                    cache.set_cooldown(f"emb:{fp}", settings.gemini_quota_cooldown_seconds)
                    continue
                if code in (401, 403):
                    cache.set_cooldown(f"key:{fp}", settings.gemini_auth_cooldown_seconds)
                    continue
                return None
            except Exception:
                return None
        return None

    def embed_document(self, text: str) -> list[float] | None:
        return self._embed_single(text, "RETRIEVAL_DOCUMENT")

    def embed_documents(self, texts: list[str]) -> list[list[float] | None]:
        if not texts:
            return []
        keys, model_name = self._keys_and_model()
        if not keys:
            return [None] * len(texts)
        # Lấy key đầu tiên không bị cooldown (nếu tất cả đều cooldown thì thử key đầu)
        key = next((k for k in keys
                    if not cache.is_in_cooldown(f"key:{cache.key_fingerprint(k)}")
                    and not cache.is_in_cooldown(f"emb:{cache.key_fingerprint(k)}")), keys[0])
        try:
            import httpx

            url = f"https://generativelanguage.googleapis.com/v1beta/models/{model_name}:batchEmbedContents"
            payload = {
                "requests": [
                    {
                        "model": f"models/{model_name}",
                        "content": {"parts": [{"text": (t or "").strip()}]},
                        "taskType": "RETRIEVAL_DOCUMENT",
                        "outputDimensionality": EMBEDDING_DIM,
                    }
                    for t in texts
                ]
            }
            resp = httpx.post(url, json=payload, headers={"x-goog-api-key": key}, timeout=15.0)
            resp.raise_for_status()
            embeddings = resp.json().get("embeddings", [])
            if len(embeddings) != len(texts):
                return [self.embed_document(t) for t in texts]
            out: list[list[float] | None] = []
            for e in embeddings:
                vals = e.get("values") if isinstance(e, dict) else None
                out.append([float(v) for v in vals] if vals and len(vals) == EMBEDDING_DIM else None)
            return out
        except Exception:
            return [None] * len(texts)

    def embed_query(self, text: str) -> list[float] | None:
        return self._embed_single(text, "RETRIEVAL_QUERY")


class MockEmbedder:
    """Deterministic offline embedder for pytest (zero network calls).

    Produces L2-normalized bag-of-tokens hash vectors so shared VI/EN terms yield high cosine similarity.
    """

    def __init__(self, fail: bool = False):
        self.fail = fail

    def _encode(self, text: str) -> list[float] | None:
        if self.fail or not (text or "").strip():
            return None
        norm = rules.strip_accents(text.lower())
        tokens = _TOKEN_RE.findall(norm)
        if not tokens:
            return None
        vec = [0.0] * EMBEDDING_DIM
        for tok in tokens:
            h = int(hashlib.sha256(tok.encode("utf-8")).hexdigest()[:8], 16)
            vec[h % EMBEDDING_DIM] += 1.0
        mag = math.sqrt(sum(v * v for v in vec))
        if mag == 0:
            return None
        return [v / mag for v in vec]

    def embed_document(self, text: str) -> list[float] | None:
        return self._encode(text)

    def embed_documents(self, texts: list[str]) -> list[list[float] | None]:
        return [self._encode(t) for t in texts]

    def embed_query(self, text: str) -> list[float] | None:
        return self._encode(text)


_embedder_override: Embedder | None = None


def set_embedder_override(embedder: Embedder | None) -> None:
    global _embedder_override
    _embedder_override = embedder


def get_embedder() -> Embedder:
    return _embedder_override if _embedder_override is not None else GeminiEmbedder()
