"""Embedding protocol for Policy RAG: GeminiEmbedder (production) and MockEmbedder (pytest)."""
from __future__ import annotations

import hashlib
import math
import re
from typing import Protocol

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

    def _key_and_model(self) -> tuple[str, str]:
        key = (self._api_key if self._api_key is not None else settings.gemini_api_key).strip()
        model_name = (self._model or settings.gemini_embedding_model or "gemini-embedding-001").strip()
        return key, model_name

    def _embed_single(self, text: str, task_type: str) -> list[float] | None:
        key, model_name = self._key_and_model()
        if not key or not (text or "").strip():
            return None
        try:
            import httpx

            url = f"https://generativelanguage.googleapis.com/v1beta/models/{model_name}:embedContent"
            payload = {
                "model": f"models/{model_name}",
                "content": {"parts": [{"text": text.strip()}]},
                "taskType": task_type,
                "outputDimensionality": EMBEDDING_DIM,
            }
            resp = httpx.post(url, json=payload, headers={"x-goog-api-key": key}, timeout=EMBED_TIMEOUT_SECONDS)
            resp.raise_for_status()
            vals = resp.json().get("embedding", {}).get("values")
            if not vals or len(vals) != EMBEDDING_DIM:
                return None
            return [float(v) for v in vals]
        except Exception:
            return None

    def embed_document(self, text: str) -> list[float] | None:
        return self._embed_single(text, "RETRIEVAL_DOCUMENT")

    def embed_documents(self, texts: list[str]) -> list[list[float] | None]:
        if not texts:
            return []
        key, model_name = self._key_and_model()
        if not key:
            return [None] * len(texts)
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
