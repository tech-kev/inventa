"""Thin OpenRouter HTTP client. The API key is passed per call and never logged."""

from __future__ import annotations

import time

import httpx

BASE = "https://openrouter.ai/api/v1"
TIMEOUT = httpx.Timeout(120.0, connect=15.0)
MODELS_TIMEOUT = httpx.Timeout(5.0)
MODELS_TTL_S = 3600
MODELS_FAILURE_TTL_S = 300

_models_cache: tuple[float, list] | None = None
_models_failure: tuple[float, "AiError"] | None = None


class AiError(Exception):
    def __init__(self, message: str, status: int | None = None):
        super().__init__(message)
        self.status = status


def _headers(api_key: str, referer: str | None) -> dict:
    return {
        "Authorization": f"Bearer {api_key}",
        "HTTP-Referer": referer or "https://github.com/tech-kev/inventa",
        "X-Title": "Inventa",
    }


def _error(resp: httpx.Response) -> AiError:
    try:
        detail = resp.json().get("error", {})
        msg = detail.get("message") if isinstance(detail, dict) else str(detail)
    except ValueError:
        msg = resp.text[:300]
    return AiError(f"OpenRouter {resp.status_code}: {msg or 'Fehler'}", resp.status_code)


def request(method: str, path: str, api_key: str, referer: str | None = None, **kwargs) -> dict:
    try:
        with httpx.Client(timeout=TIMEOUT) as c:
            resp = c.request(method, f"{BASE}{path}", headers=_headers(api_key, referer), **kwargs)
    except httpx.HTTPError as e:
        raise AiError(f"OpenRouter nicht erreichbar: {e.__class__.__name__}") from e
    if resp.status_code >= 400:
        raise _error(resp)
    return resp.json() if resp.content else {}


def chat(api_key: str, payload: dict, referer: str | None = None) -> dict:
    data = request("POST", "/chat/completions", api_key, referer, json=payload)
    if "error" in data:
        err = data["error"]
        raise AiError(f"OpenRouter: {err.get('message', err) if isinstance(err, dict) else err}")
    return data


def _fetch_models() -> list[dict]:
    try:
        with httpx.Client(timeout=MODELS_TIMEOUT) as c:
            resp = c.get(f"{BASE}/models", params={"input_modalities": "image"})
    except httpx.HTTPError as e:
        raise AiError("Modellliste nicht erreichbar.") from e
    if resp.status_code >= 400:
        raise _error(resp)
    try:
        return resp.json().get("data", [])
    except ValueError as e:
        raise AiError("Modellliste nicht lesbar.") from e


def list_models(force: bool = False) -> list[dict]:
    """Public model list, cached for an hour. Called from request handlers (cost estimate in the
    inbox stats), so it uses a short timeout and remembers failures for a few minutes instead of
    hitting an unreachable OpenRouter on every request. On failure a stale list is still used."""
    global _models_cache, _models_failure
    now = time.time()
    if not force:
        if _models_cache and now - _models_cache[0] < MODELS_TTL_S:
            return _models_cache[1]
        if _models_failure and now - _models_failure[0] < MODELS_FAILURE_TTL_S:
            if _models_cache:
                return _models_cache[1]
            raise AiError(str(_models_failure[1]), _models_failure[1].status)
    try:
        models = _fetch_models()
    except AiError as e:
        _models_failure = (now, e)
        if _models_cache and not force:
            return _models_cache[1]
        raise
    _models_cache = (now, models)
    _models_failure = None
    return models


def batch_model_id(model: str) -> str | None:
    """The batch variant of a model ("<id>:batch"), if OpenRouter offers one."""
    try:
        ids = {m.get("id") for m in list_models()}
    except AiError:
        return None
    candidate = f"{model}:batch"
    return candidate if candidate in ids else None
