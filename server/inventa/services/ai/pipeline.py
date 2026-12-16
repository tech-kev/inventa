"""AI queue: picks items waiting for analysis, sends them to OpenRouter and
stores the suggestions. Runs in the background scheduler (one run at a time).
"""

from __future__ import annotations

import base64
import logging
import threading
import time
from dataclasses import dataclass
from datetime import datetime, timedelta

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from ... import settings_store as st
from ...db import SessionLocal, WriteSession
from ...models import AiJob, AiSuggestion, Item, Location, Photo, utcnow
from .. import activity, images
from .. import locations as loc_svc
from . import client, schema

log = logging.getLogger("inventa.ai")

_run_lock = threading.Lock()
_manual_requested = threading.Event()
# Manual runs may be limited to single items ("Neu analysieren" in the inbox).
_manual_lock = threading.Lock()
_manual_all = False
_manual_ids: set[str] = set()

# Rough per-item token use for cost estimates before any real jobs exist.
EST_PROMPT_TOKENS_PER_ITEM = 1400
EST_COMPLETION_TOKENS_PER_ITEM = 180


@dataclass
class QueueEntry:
    item_id: str
    photo_id: str
    ai_path: str
    note: str
    quantity: int
    path: str
    uploaded_at: datetime
    hint: str = ""


@dataclass
class PipelineState:
    paused: bool
    reason: str | None


# --- configuration and state ----------------------------------------------------


def month_start(now: datetime | None = None) -> datetime:
    now = now or utcnow()
    return now.replace(day=1, hour=0, minute=0, second=0, microsecond=0)


def month_cost(db: Session) -> float:
    return float(db.scalar(select(func.coalesce(func.sum(AiJob.cost_usd), 0.0)).where(AiJob.created_at >= month_start())) or 0.0)


def state(db: Session) -> PipelineState:
    if not st.get(db, "ai_enabled"):
        return PipelineState(True, "Die KI-Analyse ist in den Einstellungen ausgeschaltet.")
    if not st.get_secret(db, "openrouter_api_key"):
        return PipelineState(True, "Kein OpenRouter-API-Key hinterlegt (Einstellungen → KI).")
    budget = float(st.get(db, "ai_monthly_budget_usd") or 0)
    spent = month_cost(db)
    if budget > 0 and spent >= budget:
        return PipelineState(True, f"Monatsbudget erreicht ({spent:.2f} von {budget:.2f} USD). Die Analyse ist bis zum Monatswechsel pausiert.")
    return PipelineState(False, None)


def queue(db: Session) -> list[QueueEntry]:
    """Items waiting for analysis whose main photo is on the server."""
    max_attempts = int(st.get(db, "ai_max_attempts"))
    items = db.scalars(
        select(Item).where(Item.status == "ai_pending", Item.deleted_at.is_(None), Item.ai_attempts < max_attempts)
        .order_by(Item.created_at)
    ).all()
    from .batch import active_item_ids

    in_batch = active_item_ids(db)
    out = []
    for item in items:
        if item.id in in_batch:
            continue
        photo = db.scalars(
            select(Photo).where(Photo.item_id == item.id, Photo.deleted_at.is_(None), Photo.uploaded_at.is_not(None))
            .order_by(Photo.position, Photo.created_at).limit(1)
        ).first()
        if photo is None or not photo.ai_path or not images.abs_path(photo.ai_path).exists():
            continue
        loc = db.get(Location, item.location_id) if item.location_id else None
        out.append(QueueEntry(item.id, photo.id, photo.ai_path, item.user_note or "", item.quantity,
                              loc_svc.path_text(db, loc) if loc else "", photo.uploaded_at, item.ai_hint or ""))
    return out


def _stalled_statement():
    """Items without a name that are not in the queue: AI was off at upload time, or it gave up."""
    has_photo = (
        select(Photo.id).where(Photo.item_id == Item.id, Photo.deleted_at.is_(None), Photo.uploaded_at.is_not(None),
                               Photo.ai_path.is_not(None)).exists()
    )
    return select(Item).where(Item.status == "new", Item.name == "", Item.deleted_at.is_(None), has_photo)


def stalled_count(db: Session) -> int:
    return db.scalar(select(func.count()).select_from(_stalled_statement().subquery())) or 0


def requeue_stalled(db: Session) -> int:
    """Manual "analyse all open": unnamed items get back into the queue with fresh attempts."""
    items = db.scalars(_stalled_statement()).all()
    for item in items:
        item.status = "ai_pending"
        item.ai_attempts = 0
    max_attempts = int(st.get(db, "ai_max_attempts"))
    for item in db.scalars(select(Item).where(Item.status == "ai_pending", Item.deleted_at.is_(None),
                                              Item.ai_attempts >= max_attempts)):
        item.ai_attempts = 0
    return len(items)


def due(db: Session, entries: list[QueueEntry], now: datetime | None = None) -> bool:
    """Automatic trigger: N items reached, or no new item for X minutes."""
    if not entries:
        return False
    if len(entries) >= int(st.get(db, "ai_trigger_count")):
        return True
    newest = max(e.uploaded_at for e in entries)
    return (now or utcnow()) - newest >= timedelta(minutes=int(st.get(db, "ai_trigger_idle_minutes")))


def request_manual_run(item_ids: set[str] | None = None) -> None:
    """Ask for a run outside the automatic trigger; `item_ids` limits it to those items."""
    global _manual_all
    with _manual_lock:
        if item_ids is None:
            _manual_all = True
        else:
            _manual_ids.update(item_ids)
    _manual_requested.set()


def is_running() -> bool:
    """A manual run is waiting for the scheduler or a run is in progress."""
    return _manual_requested.is_set() or _run_lock.locked()


def _take_manual_request() -> tuple[bool, set[str] | None]:
    """(requested, only these ids or None for all)."""
    global _manual_all
    requested = _manual_requested.is_set()
    _manual_requested.clear()
    with _manual_lock:
        only = None if _manual_all or not _manual_ids else set(_manual_ids)
        _manual_all = False
        _manual_ids.clear()
    return requested, only


# --- request building -----------------------------------------------------------


def context_block(index: int, e: QueueEntry) -> str:
    block = (
        f"Bild {index}\n"
        f"item_id: {e.item_id}\n"
        f"Nutzer-Notiz: {e.note.strip() or '–'}\n"
        f"Menge: {e.quantity}\n"
        f"Ort: {e.path or '–'}"
    )
    if e.hint.strip():
        block += f"\nKorrektur des Nutzers zum letzten Vorschlag (bitte berücksichtigen): {e.hint.strip()}"
    return block


def build_messages(prompt: str, entries: list[QueueEntry], image_url) -> list[dict]:
    """`image_url(entry)` returns a data URL (direct mode) or a signed public URL (batch)."""
    content: list[dict] = [{
        "type": "text",
        "text": f"Analysiere die folgenden {len(entries)} Bilder. Vor jedem Bild steht sein Kontextblock. "
                "Gib für jedes Bild genau einen Eintrag mit seiner item_id zurück.",
    }]
    for i, e in enumerate(entries, 1):
        content.append({"type": "text", "text": context_block(i, e)})
        content.append({"type": "image_url", "image_url": {"url": image_url(e)}})
    # The system prompt is identical for every request, so providers can cache it.
    return [{"role": "system", "content": prompt}, {"role": "user", "content": content}]


def data_url(e: QueueEntry) -> str:
    raw = images.abs_path(e.ai_path).read_bytes()
    return "data:image/jpeg;base64," + base64.b64encode(raw).decode()


def build_payload(model: str, prompt: str, entries: list[QueueEntry], image_url=data_url) -> dict:
    return {
        "model": model,
        "messages": build_messages(prompt, entries, image_url),
        "response_format": schema.response_format(),
        "temperature": 0.2,
        "max_tokens": 400 + 350 * len(entries),
    }


def usage_of(response: dict) -> tuple[float, int, int]:
    usage = response.get("usage") or {}
    return float(usage.get("cost") or 0.0), int(usage.get("prompt_tokens") or 0), int(usage.get("completion_tokens") or 0)


def content_of(response: dict) -> str | None:
    choices = response.get("choices") or []
    if not choices:
        return None
    return (choices[0].get("message") or {}).get("content")


# --- storing results ------------------------------------------------------------


def apply_results(db: Session, job: AiJob, model: str, requested: list[str], content, raw: dict | None) -> tuple[int, list[str]]:
    """Store valid suggestions; failed items get another attempt (or give up)."""
    valid, retry = schema.validate_response(content, requested)
    max_attempts = int(st.get(db, "ai_max_attempts"))
    for item_id, entry in valid.items():
        item = db.get(Item, item_id)
        if item is None or item.deleted_at is not None:
            continue
        db.add(AiSuggestion(item_id=item_id, job_id=job.id, name=entry["name"], description=entry["description"],
                            category=entry["category"], tags=entry["tags"], synonyms=entry["synonyms"],
                            confidence=entry["confidence"], model=model, raw_json={"entry": entry}))
        if item.status == "ai_pending":
            item.status = "suggested"
        item.ai_hint = ""
        activity.log(db, None, "ai_suggested", "item", item_id, entry["name"], {"confidence": entry["confidence"]})
    mark_failed(db, retry, max_attempts)
    return len(valid), retry


def mark_failed(db: Session, item_ids: list[str], max_attempts: int) -> None:
    for item_id in item_ids:
        item = db.get(Item, item_id)
        if item is None:
            continue
        item.ai_attempts += 1
        if item.ai_attempts >= max_attempts and item.status == "ai_pending":
            # Give up quietly; the item stays usable and can be named by hand.
            item.status = "new"
            activity.log(db, None, "updated", "item", item_id, "KI-Analyse nach mehreren Versuchen aufgegeben")


# --- runs -----------------------------------------------------------------------


def run_direct(entries: list[QueueEntry], api_key: str, model: str, prompt: str, referer: str | None) -> dict:
    """One "Sammelanfrage" per chunk of entries."""
    stats = {"jobs": 0, "suggested": 0, "retry": 0, "errors": []}
    with SessionLocal() as db:
        per_request = int(st.get(db, "ai_images_per_request"))
    for start in range(0, len(entries), per_request):
        with SessionLocal() as db:
            if state(db).paused:
                break
        chunk = entries[start:start + per_request]
        ids = [e.item_id for e in chunk]
        with WriteSession() as db:
            job = AiJob(mode="direct", status="running", model=model, item_ids=ids, started_at=utcnow())
            db.add(job)
            db.commit()
            job_id = job.id
        t0 = time.monotonic()
        try:
            response = client.chat(api_key, build_payload(model, prompt, chunk), referer)
            error = None
        except client.AiError as e:
            response, error = None, str(e)
        with WriteSession() as db:
            job = db.get(AiJob, job_id)
            job.finished_at = utcnow()
            if response is None:
                job.status, job.error = "failed", error
                mark_failed(db, ids, int(st.get(db, "ai_max_attempts")))
                stats["errors"].append(error)
            else:
                job.cost_usd, job.prompt_tokens, job.completion_tokens = usage_of(response)
                ok, retry = apply_results(db, job, response.get("model") or model, ids, content_of(response), response)
                job.status = "completed" if not retry else "partial"
                job.note = f"{ok} Vorschläge, {len(retry)} erneut eingereiht, {time.monotonic() - t0:.1f}s"
                stats["suggested"] += ok
                stats["retry"] += len(retry)
            db.commit()
        stats["jobs"] += 1
    return stats


INTERRUPTED = "Abgebrochen durch Neustart"


def fail_interrupted_jobs() -> int:
    """At startup: direct jobs still marked running were cut off by a restart while waiting for
    OpenRouter. They fail like any failed request, so their items count an attempt and go back to
    the queue (or give up). Batch jobs are never "running"; they live on at OpenRouter and are
    polled further."""
    with WriteSession() as db:
        jobs = db.scalars(select(AiJob).where(AiJob.status == "running", AiJob.mode != "batch")).all()
        max_attempts = int(st.get(db, "ai_max_attempts"))
        for job in jobs:
            job.status, job.error, job.finished_at = "failed", INTERRUPTED, utcnow()
            mark_failed(db, list(job.item_ids or []), max_attempts)
        db.commit()
        if jobs:
            log.warning("%d AI job(s) interrupted by a restart marked as failed", len(jobs))
        return len(jobs)


def run_once(force: bool = False) -> dict | None:
    """Called by the scheduler every minute; `force` = manual "Jetzt analysieren"."""
    if not _run_lock.acquire(blocking=False):
        return None
    try:
        requested, only = _take_manual_request()
        with SessionLocal() as db:
            s = state(db)
            if s.paused:
                return {"skipped": s.reason}
            entries = queue(db)
            trigger = st.get(db, "ai_trigger")
            auto_due = trigger == "auto" and due(db, entries)
            if requested and not force and only is not None and not auto_due:
                entries = [e for e in entries if e.item_id in only]
            if not entries or not (force or requested or auto_due):
                return {"skipped": "nichts fällig"}
            api_key = st.get_secret(db, "openrouter_api_key")
            model = st.get(db, "ai_model")
            prompt = st.get(db, "ai_prompt")
            referer = st.public_base_url(db) or None
            batch = bool(st.get(db, "ai_batch_enabled"))
        if batch:
            from . import batch as batch_mod

            result = batch_mod.submit(entries, api_key, model, prompt, referer)
            if result is not None:
                return result
            # No batch variant / submission failed: fall back to direct requests.
        return run_direct(entries, api_key, model, prompt, referer)
    finally:
        _run_lock.release()


def scheduler_tick() -> None:
    run_once()
    from . import batch as batch_mod

    batch_mod.poll()


# --- stats ----------------------------------------------------------------------


def estimate_cost(db: Session, n_items: int) -> float | None:
    if n_items <= 0:
        return 0.0
    recent = db.execute(
        select(AiJob.cost_usd, AiJob.item_ids).where(AiJob.mode.in_(("direct", "batch")), AiJob.cost_usd > 0)
        .order_by(AiJob.created_at.desc()).limit(20)
    ).all()
    items = sum(len(ids or []) for _, ids in recent)
    if items:
        return round(sum(c for c, _ in recent) / items * n_items, 4)
    model_id = st.get(db, "ai_model")
    try:
        model = next((m for m in client.list_models() if m.get("id") == model_id), None)
    except client.AiError:
        model = None
    if not model:
        return None
    p = model.get("pricing") or {}
    per_item = float(p.get("prompt") or 0) * EST_PROMPT_TOKENS_PER_ITEM + float(p.get("completion") or 0) * EST_COMPLETION_TOKENS_PER_ITEM
    factor = 0.5 if st.get(db, "ai_batch_enabled") else 1.0
    return round(per_item * n_items * factor, 4)


def monthly_costs(db: Session) -> list[dict]:
    rows = db.execute(
        select(func.strftime("%Y-%m", AiJob.created_at), func.sum(AiJob.cost_usd), func.count(),
               func.sum(AiJob.prompt_tokens), func.sum(AiJob.completion_tokens))
        .group_by(func.strftime("%Y-%m", AiJob.created_at)).order_by(func.strftime("%Y-%m", AiJob.created_at).desc())
    ).all()
    return [{"month": m, "cost_usd": round(float(c or 0), 4), "jobs": n, "prompt_tokens": int(pt or 0),
             "completion_tokens": int(ct or 0)} for m, c, n, pt, ct in rows]

