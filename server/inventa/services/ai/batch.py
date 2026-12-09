"""Batch mode via the OpenRouter Batch API (half price, delayed results).

Batch requests may only reference images by public URL. For every image the
server issues a random, signed URL {base}/ai-img/{token}.jpg (256 bit, stored
only as a hash, limited lifetime) that serves the downscaled AI version without
login. All tokens of a batch are revoked as soon as it completes or fails.

Whenever batch mode is not possible (no batch variant of the model, no public
https base URL, submission error, recent batch failure), the pipeline falls
back to direct collective requests.
"""

from __future__ import annotations

import logging
import threading
import time
from datetime import timedelta

from sqlalchemy import select, update
from sqlalchemy.orm import Session

from ... import security
from ... import settings_store as st
from ...db import SessionLocal, WriteSession
from ...models import AiImageToken, AiJob, utcnow
from . import client, pipeline

log = logging.getLogger("inventa.ai.batch")

ACTIVE = ("submitted", "validating", "in_progress", "finalizing")
FINAL_OK = "completed"
FINAL_BAD = ("failed", "expired", "cancelled")
FALLBACK_AFTER_FAILURE = timedelta(hours=6)

_lock = threading.Lock()
_last_note: str | None = None
_last_failure_at = None
_last_poll: dict[str, float] = {}


def last_note() -> str | None:
    """Why the last run did not use batch mode (shown in the UI)."""
    return _last_note


def _note(text: str | None) -> None:
    global _last_note
    _last_note = text
    if text:
        log.info("Batch: %s", text)


# --- signed image URLs ----------------------------------------------------------


def issue_token(db: Session, photo_id: str, job_id: str | None, hours: int) -> str:
    token = security.base62_token(256)
    db.add(AiImageToken(token_hash=security.hash_token(token), photo_id=photo_id, job_id=job_id,
                        expires_at=utcnow() + timedelta(hours=hours)))
    return token


def resolve_token(db: Session, token: str) -> AiImageToken | None:
    if not security.is_base62(token) or len(token) > 64:
        return None
    row = db.get(AiImageToken, security.hash_token(token))
    if row is None or row.revoked_at is not None or row.expires_at <= utcnow():
        return None
    return row


def revoke_job_tokens(db: Session, job_id: str) -> int:
    res = db.execute(
        update(AiImageToken).where(AiImageToken.job_id == job_id, AiImageToken.revoked_at.is_(None)).values(revoked_at=utcnow())
    )
    return res.rowcount or 0


def active_item_ids(db: Session) -> set[str]:
    ids: set[str] = set()
    for item_ids in db.scalars(select(AiJob.item_ids).where(AiJob.mode == "batch", AiJob.status.in_(ACTIVE))):
        ids.update(item_ids or [])
    return ids


# --- submit ---------------------------------------------------------------------


def submit(entries: list[pipeline.QueueEntry], api_key: str, model: str, prompt: str, referer: str | None):
    """Submit one batch for all entries. Returns stats, or None to fall back."""
    with SessionLocal() as db:
        base = st.public_base_url(db)
        per_request = int(st.get(db, "ai_images_per_request"))
        hours = int(st.get(db, "ai_url_validity_hours"))
        busy = active_item_ids(db)
    entries = [e for e in entries if e.item_id not in busy]
    if not entries:
        return {"skipped": "Alle wartenden Gegenstände stecken schon in einem Batch."}
    if not base.startswith("https://"):
        _note("Batch braucht eine öffentliche https-Basis-URL. Sammelanfrage genutzt.")
        return None
    if _last_failure_at and utcnow() - _last_failure_at < FALLBACK_AFTER_FAILURE:
        _note("Der letzte Batch ist fehlgeschlagen. Vorübergehend werden Sammelanfragen genutzt.")
        return None
    batch_model = client.batch_model_id(model)
    if batch_model is None:
        _note(f"Das Modell {model} hat keinen Batch-Endpoint. Sammelanfrage genutzt.")
        return None

    ids = [e.item_id for e in entries]
    with WriteSession() as db:
        job = AiJob(mode="batch", status="submitted", model=batch_model, item_ids=ids, started_at=utcnow())
        db.add(job)
        db.flush()
        urls = {e.photo_id: f"{base}/ai-img/{issue_token(db, e.photo_id, job.id, hours)}.jpg" for e in entries}
        db.commit()
        job_id = job.id

    requests = []
    for n, start in enumerate(range(0, len(entries), per_request)):
        chunk = entries[start:start + per_request]
        body = pipeline.build_payload(batch_model, prompt, chunk, image_url=lambda e: urls[e.photo_id])
        requests.append({"custom_id": f"{job_id}:{n}:" + ",".join(e.item_id for e in chunk), "body": body})
    # endpoint and model before requests: OpenRouter streams the body.
    payload = {"endpoint": "/v1/chat/completions", "model": batch_model, "requests": requests}
    try:
        res = client.request("POST", "/batches", api_key, referer, json=payload)
    except client.AiError as e:
        with WriteSession() as db:
            j = db.get(AiJob, job_id)
            j.status, j.error, j.finished_at = "failed", str(e), utcnow()
            revoke_job_tokens(db, job_id)
            db.commit()
        _note(f"Batch konnte nicht eingereicht werden ({e}). Sammelanfrage genutzt.")
        return None
    with WriteSession() as db:
        j = db.get(AiJob, job_id)
        j.openrouter_batch_id = res.get("id")
        j.status = res.get("status") or "validating"
        j.note = f"{len(requests)} Anfragen, {len(entries)} Bilder"
        db.commit()
    _note(None)
    return {"batch": res.get("id"), "items": len(entries), "requests": len(requests)}


# --- poll -----------------------------------------------------------------------


def _results(api_key: str, batch: dict) -> list[dict]:
    inline = batch.get("results")
    if isinstance(inline, list):
        return inline
    out, cursor = [], None
    while True:
        params = {"limit": 500}
        if cursor:
            params["cursor"] = cursor
        page = client.request("GET", f"/batches/{batch['id']}/results", api_key, params=params)
        out.extend(page.get("data") or page.get("results") or [])
        cursor = page.get("next_cursor") or page.get("cursor")
        if not cursor or not page.get("has_more", bool(cursor)):
            return out


def _completion(result: dict) -> dict | None:
    """Result entries wrap the chat completion; accept the documented and the OpenAI-style shape."""
    resp = result.get("response")
    if not isinstance(resp, dict):
        return None
    body = resp.get("body")
    return body if isinstance(body, dict) else resp


def _finish(job_id: str, api_key: str, batch: dict) -> None:
    global _last_failure_at
    status = batch.get("status")
    with WriteSession() as db:
        job = db.get(AiJob, job_id)
        max_attempts = int(st.get(db, "ai_max_attempts"))
        if status == FINAL_OK:
            done, retry, cost, pt, ct = 0, [], 0.0, 0, 0
            try:
                results = _results(api_key, batch)
            except client.AiError as e:
                results = []
                job.error = str(e)
            seen = set()
            for r in results:
                custom = str(r.get("custom_id") or "")
                requested = custom.split(":", 2)[2].split(",") if custom.count(":") >= 2 else []
                seen.update(requested)
                completion = _completion(r)
                if completion is None or r.get("error"):
                    pipeline.mark_failed(db, requested, max_attempts)
                    retry.extend(requested)
                    continue
                c, p, k = pipeline.usage_of(completion)
                cost, pt, ct = cost + c, pt + p, ct + k
                ok, rt = pipeline.apply_results(db, job, completion.get("model") or job.model, requested,
                                                pipeline.content_of(completion), completion)
                done += ok
                retry.extend(rt)
            missing = [i for i in (job.item_ids or []) if i not in seen]
            pipeline.mark_failed(db, missing, max_attempts)
            batch_cost = (batch.get("usage") or {}).get("cost") if isinstance(batch.get("usage"), dict) else batch.get("cost")
            job.cost_usd = float(batch_cost) if batch_cost not in (None, "") else cost
            job.prompt_tokens, job.completion_tokens = pt, ct
            job.status = "completed" if not retry and not missing else "partial"
            job.note = f"{done} Vorschläge, {len(retry) + len(missing)} erneut eingereiht"
        else:
            job.status = "failed"
            job.error = f"Batch {status}: {batch.get('error') or batch.get('errors') or ''}".strip()
            pipeline.mark_failed(db, list(job.item_ids or []), max_attempts)
            _last_failure_at = utcnow()
        job.finished_at = utcnow()
        # Images must not stay reachable once the provider is done with them.
        revoke_job_tokens(db, job_id)
        db.commit()
    try:
        client.request("DELETE", f"/batches/{batch['id']}", api_key)
    except client.AiError:
        pass


def poll(force: bool = False) -> int:
    """Check active batches (at most once a minute each). Returns the number finished."""
    if not _lock.acquire(blocking=False):
        return 0
    try:
        with SessionLocal() as db:
            jobs = [(j.id, j.openrouter_batch_id, j.started_at) for j in
                    db.scalars(select(AiJob).where(AiJob.mode == "batch", AiJob.status.in_(ACTIVE)))]
            api_key = st.get_secret(db, "openrouter_api_key")
            hours = int(st.get(db, "ai_url_validity_hours"))
        finished = 0
        for job_id, batch_id, started in jobs:
            if not force and time.monotonic() - _last_poll.get(job_id, 0) < 55:
                continue
            _last_poll[job_id] = time.monotonic()
            if not batch_id or not api_key:
                continue
            try:
                batch = client.request("GET", f"/batches/{batch_id}", api_key)
            except client.AiError as e:
                log.warning("Batch-Status nicht abrufbar: %s", e)
                if started and utcnow() - started > timedelta(hours=hours):
                    _finish(job_id, api_key, {"id": batch_id, "status": "expired"})
                    finished += 1
                continue
            status = batch.get("status")
            if status == FINAL_OK or status in FINAL_BAD:
                _finish(job_id, api_key, batch)
                finished += 1
            elif status:
                with WriteSession() as db:
                    db.get(AiJob, job_id).status = status if status in ACTIVE else "in_progress"
                    db.commit()
        return finished
    finally:
        _lock.release()


def reset_state() -> None:
    """For tests."""
    global _last_note, _last_failure_at
    _last_note = None
    _last_failure_at = None
    _last_poll.clear()


__all__ = ["submit", "poll", "issue_token", "resolve_token", "revoke_job_tokens", "active_item_ids", "last_note"]
