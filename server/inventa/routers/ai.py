"""Inbox (all users) and AI administration (admins)."""

from __future__ import annotations

import asyncio
import base64
import time

from fastapi import APIRouter, Depends, File, HTTPException, UploadFile
from fastapi.responses import FileResponse
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import auth
from .. import settings_store as st
from ..db import get_db
from ..models import AiJob, AiSuggestion, Item, Photo
from ..serializers import suggestion_out, ts
from ..services import activity, images
from ..services import inventory as inv
from ..services.ai import batch as batch_mod
from ..services.ai import client, pipeline, schema
from ..worker import scheduler
from .items import _with_path

router = APIRouter(prefix="/api", tags=["ai"])
public = APIRouter(tags=["ai"])


def latest_suggestions(db: Session, item_ids: list[str]) -> dict[str, AiSuggestion]:
    out: dict[str, AiSuggestion] = {}
    if not item_ids:
        return out
    rows = db.scalars(
        select(AiSuggestion).where(AiSuggestion.item_id.in_(item_ids), AiSuggestion.deleted_at.is_(None))
        .order_by(AiSuggestion.created_at)
    )
    for s in rows:
        out[s.item_id] = s  # last one wins
    return out


@router.get("/inbox")
def inbox(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    items = db.scalars(
        select(Item).where(Item.status == "suggested", Item.deleted_at.is_(None)).order_by(Item.created_at)
    ).all()
    out = _with_path(db, list(items))
    sugg = latest_suggestions(db, [i.id for i in items])
    for d in out:
        s = sugg.get(d["id"])
        d["suggestion"] = suggestion_out(s) if s else None
    return out


@router.get("/inbox/stats")
def inbox_stats(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    pending = len(pipeline.queue(db))
    stalled = pipeline.stalled_count(db)
    s = pipeline.state(db)
    return {
        "pending": pending,
        # Unnamed items outside the queue; "Jetzt analysieren" takes them along.
        "stalled": stalled,
        "analyzable": pending + stalled,
        # "Jetzt analysieren" was pressed or a run is in progress: clients show that instead of the button.
        "running": pipeline.is_running(),
        "estimated_cost_usd": pipeline.estimate_cost(db, pending + stalled),
        "trigger": st.get(db, "ai_trigger"),
        "paused": s.paused,
        "pause_reason": s.reason,
        "confirm_threshold": float(st.get(db, "ai_confirm_threshold")),
        "batch": bool(st.get(db, "ai_batch_enabled")),
        "batch_active_items": len(batch_mod.active_item_ids(db)),
        "batch_note": batch_mod.last_note() if st.get(db, "ai_batch_enabled") else None,
        "month_cost_usd": round(pipeline.month_cost(db), 4),
        "budget_usd": float(st.get(db, "ai_monthly_budget_usd")),
    }


@router.post("/inbox/analyze")
def analyze_now(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    """Analyse everything open right away, regardless of the automatic trigger."""
    s = pipeline.state(db)
    if s.paused:
        raise HTTPException(409, s.reason)
    pipeline.requeue_stalled(db)
    db.commit()
    n = len(pipeline.queue(db))
    if n == 0:
        return {"queued": 0, "message": "Keine Gegenstände warten auf die Analyse."}
    pipeline.request_manual_run()
    scheduler.trigger("ai")
    return {"queued": n, "message": f"Analyse von {n} Gegenständen gestartet."}


class ConfirmIn(BaseModel):
    item_ids: list[str] = Field(min_length=1, max_length=500)
    min_confidence: float | None = None


def apply_suggestion(item: Item, s: AiSuggestion | None) -> dict:
    """Fields the user filled in themselves win over the suggestion."""
    if s is None:
        return {"status": "confirmed"}
    return {
        "name": item.name or s.name,
        "description": item.description or s.description,
        "category": item.category or s.category,
        "tags": [t.name for t in item.tags] or list(s.tags or []),
        "synonyms": list(item.synonyms or []) or list(s.synonyms or []),
        "status": "confirmed",
    }


@router.post("/inbox/confirm")
def confirm(body: ConfirmIn, p: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    """Bulk confirm with the stored suggestion (optionally only above a confidence)."""
    sugg = latest_suggestions(db, body.item_ids)
    done = []
    for item_id in body.item_ids:
        item = db.get(Item, item_id)
        if item is None or item.deleted_at is not None or item.status != "suggested":
            continue
        s = sugg.get(item_id)
        if body.min_confidence is not None and (s is None or s.confidence < body.min_confidence):
            continue
        inv.update_item(db, p.user.id, item, apply_suggestion(item, s))
        done.append(item_id)
    db.commit()
    return {"confirmed": done}


class ReanalyzeIn(BaseModel):
    hint: str = Field(default="", max_length=2000)


@router.post("/items/{item_id}/reanalyze")
def reanalyze(item_id: str, body: ReanalyzeIn, p: auth.Principal = Depends(auth.current),
              db: Session = Depends(get_db)):
    """Queue one item for a fresh AI analysis, optionally with the user's corrections as a hint.

    Goes through the normal pipeline, so budget pause, batch mode and attempt
    limits apply. Only this item is analysed, other waiting items keep their trigger.
    """
    item = inv.get_item(db, item_id)
    s = pipeline.state(db)
    if s.paused:
        raise HTTPException(409, s.reason)
    if item.id in batch_mod.active_item_ids(db):
        raise HTTPException(409, "Dieser Gegenstand wird gerade im Batch-Modus analysiert.")
    photo = db.scalars(
        select(Photo).where(Photo.item_id == item.id, Photo.deleted_at.is_(None), Photo.uploaded_at.is_not(None),
                            Photo.ai_path.is_not(None))
        .order_by(Photo.position, Photo.created_at).limit(1)
    ).first()
    if photo is None:
        raise HTTPException(409, "Für die Analyse fehlt ein hochgeladenes Foto.")
    item.status = "ai_pending"
    item.ai_attempts = 0
    item.ai_hint = body.hint.strip()
    item.updated_by = p.user.id
    activity.log(db, p.user.id, "updated", "item", item.id, f"{item.name or 'Gegenstand'}: neu analysieren",
                 {"reanalyze": True, "hint": item.ai_hint or None})
    db.commit()
    pipeline.request_manual_run({item.id})
    scheduler.trigger("ai")
    return _with_path(db, [item])[0]


# --- admin ----------------------------------------------------------------------


@router.get("/admin/ai/models")
def models(_: auth.Principal = Depends(auth.admin)):
    try:
        data = client.list_models()
    except client.AiError as e:
        raise HTTPException(502, str(e)) from e
    ids = {m.get("id") for m in data}
    out = []
    for m in data:
        arch = m.get("architecture") or {}
        if m.get("id", "").endswith(":batch") or "text" not in (arch.get("output_modalities") or ["text"]):
            continue
        if "image" not in (arch.get("input_modalities") or []):
            continue
        params = m.get("supported_parameters") or []
        pricing = m.get("pricing") or {}
        out.append({
            "id": m["id"],
            "name": m.get("name") or m["id"],
            "prompt_per_mtok": round(float(pricing.get("prompt") or 0) * 1e6, 4),
            "completion_per_mtok": round(float(pricing.get("completion") or 0) * 1e6, 4),
            "structured_outputs": "structured_outputs" in params or "response_format" in params,
            "batch": f"{m['id']}:batch" in ids,
            "context_length": m.get("context_length"),
        })
    out.sort(key=lambda x: (not x["structured_outputs"], x["prompt_per_mtok"], x["id"]))
    return out


@router.get("/admin/ai/costs")
def costs(_: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    return {"months": pipeline.monthly_costs(db), "current_month_usd": round(pipeline.month_cost(db), 4),
            "budget_usd": float(st.get(db, "ai_monthly_budget_usd"))}


@router.get("/admin/ai/jobs")
def jobs(_: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    rows = db.scalars(select(AiJob).order_by(AiJob.created_at.desc()).limit(50))
    return [{"id": j.id, "mode": j.mode, "status": j.status, "model": j.model, "items": len(j.item_ids or []),
             "cost_usd": j.cost_usd, "prompt_tokens": j.prompt_tokens, "completion_tokens": j.completion_tokens,
             "error": j.error, "note": j.note, "created_at": ts(j.created_at), "finished_at": ts(j.finished_at)}
            for j in rows]


@router.post("/admin/ai/test")
async def test(file: UploadFile | None = File(default=None), _: auth.Principal = Depends(auth.admin),
               db: Session = Depends(get_db)):
    """Analyse one sample image and show result and cost. Counts towards the budget."""
    api_key = st.get_secret(db, "openrouter_api_key")
    if not api_key:
        raise HTTPException(409, "Bitte zuerst einen OpenRouter-API-Key speichern.")
    if file is not None:
        raw = await file.read()
        try:
            img = images._open(raw)
        except images.InvalidImage as e:
            raise HTTPException(422, str(e)) from e
        jpeg = images._jpeg(img, int(st.get(db, "ai_image_max_edge")), int(st.get(db, "ai_image_quality")))
    else:
        photo = db.scalars(
            select(Photo).where(Photo.deleted_at.is_(None), Photo.ai_path.is_not(None), Photo.item_id.is_not(None))
            .order_by(Photo.created_at.desc()).limit(1)
        ).first()
        if photo is None or not images.abs_path(photo.ai_path).exists():
            raise HTTPException(409, "Noch kein Foto vorhanden. Bitte ein Testbild hochladen.")
        jpeg = images.abs_path(photo.ai_path).read_bytes()
    entry = pipeline.QueueEntry("test-item", "test", "", "", 1, "Testort", None)
    model = st.get(db, "ai_model")
    payload = pipeline.build_payload(model, st.get(db, "ai_prompt"), [entry],
                                     image_url=lambda _e: "data:image/jpeg;base64," + base64.b64encode(jpeg).decode())
    referer = st.public_base_url(db) or None
    db.close()
    t0 = time.monotonic()
    try:
        response = await asyncio.to_thread(client.chat, api_key, payload, referer)
    except client.AiError as e:
        raise HTTPException(502, str(e)) from e
    cost, pt, ct = pipeline.usage_of(response)
    from ..db import WriteSession

    with WriteSession() as wdb:
        wdb.add(AiJob(mode="test", status="completed", model=response.get("model") or model, item_ids=[],
                      cost_usd=cost, prompt_tokens=pt, completion_tokens=ct, note="Test"))
        wdb.commit()
    valid, _ = schema.validate_response(pipeline.content_of(response), ["test-item"])
    return {
        "model": response.get("model") or model,
        "result": valid.get("test-item"),
        "raw": pipeline.content_of(response),
        "cost_usd": cost,
        "prompt_tokens": pt,
        "completion_tokens": ct,
        "duration_s": round(time.monotonic() - t0, 1),
    }


@public.get("/ai-img/{token}.jpg", include_in_schema=False)
def ai_image(token: str, db: Session = Depends(get_db)):
    """Signed, expiring URL for the AI version of one photo (batch mode). No login."""
    row = batch_mod.resolve_token(db, token)
    photo = db.get(Photo, row.photo_id) if row else None
    rel = photo.ai_path if photo and photo.deleted_at is None else None
    db.close()
    if not rel or not images.abs_path(rel).exists():
        raise HTTPException(404, "Nicht gefunden.")
    return FileResponse(images.abs_path(rel), media_type="image/jpeg",
                        headers={"Cache-Control": "no-store", "X-Robots-Tag": "noindex"})
