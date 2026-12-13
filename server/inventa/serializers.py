"""Model → JSON dicts used by the web API and the sync API."""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from .models import AiSuggestion, Item, Location, LocationType, Photo, User
from .services import locations as loc_svc


def ts(value: datetime | None) -> str | None:
    return value.isoformat().replace("+00:00", "Z") if value else None


def _meta(obj) -> dict:
    return {
        "seq": obj.seq,
        "created_at": ts(obj.created_at),
        "created_by": obj.created_by,
        "updated_at": ts(obj.updated_at),
        "updated_by": obj.updated_by,
        "deleted_at": ts(obj.deleted_at),
    }


def user_out(u: User) -> dict:
    return {"id": u.id, "username": u.username, "display_name": u.display_name, "role": u.role,
            "disabled": u.disabled, **_meta(u)}


def user_public(u: User) -> dict:
    """What every user may see about other users."""
    return {"id": u.id, "display_name": u.display_name, "seq": u.seq, "deleted_at": ts(u.deleted_at)}


def type_out(t: LocationType) -> dict:
    return {"id": t.id, "name": t.name, "icon": t.icon, "color": t.color, "position": t.position, **_meta(t)}


def location_out(loc: Location) -> dict:
    return {
        "id": loc.id,
        "number": loc.number,
        "number_label": loc_svc.format_number(loc.number),
        "name": loc.name,
        "type_id": loc.type_id,
        "parent_id": loc.parent_id,
        "note": loc.note,
        "photo_id": loc.photo_id,
        "tag_token": loc.tag_token,
        "nfc_uid": loc.nfc_uid,
        **_meta(loc),
    }


def photo_out(p: Photo) -> dict:
    return {
        "id": p.id,
        "item_id": p.item_id,
        "location_id": p.location_id,
        "position": p.position,
        "sha256": p.sha256,
        "width": p.width,
        "height": p.height,
        "size_bytes": p.size_bytes,
        "uploaded": p.uploaded_at is not None,
        **_meta(p),
    }


def item_out(item: Item, photos: list[Photo] | None = None) -> dict:
    out = {
        "id": item.id,
        "location_id": item.location_id,
        "name": item.name,
        "description": item.description,
        "category": item.category,
        "quantity": item.quantity,
        "user_note": item.user_note,
        "status": item.status,
        "tags": sorted((t.name for t in item.tags), key=str.lower),
        "synonyms": list(item.synonyms or []),
        "previous_location_id": item.previous_location_id,
        "checked_out_at": ts(item.checked_out_at),
        "checked_out_by": item.checked_out_by,
        "checkout_reason": item.checkout_reason or "",
        **_meta(item),
    }
    if photos is not None:
        out["photos"] = [photo_out(p) for p in photos]
    return out


def suggestion_out(s: AiSuggestion) -> dict:
    return {
        "id": s.id,
        "item_id": s.item_id,
        "job_id": s.job_id,
        "name": s.name,
        "description": s.description,
        "category": s.category,
        "tags": list(s.tags or []),
        "synonyms": list(s.synonyms or []),
        "confidence": s.confidence,
        "model": s.model,
        **_meta(s),
    }


def photos_for(db: Session, item_ids: list[str]) -> dict[str, list[Photo]]:
    if not item_ids:
        return {}
    rows = db.scalars(
        select(Photo)
        .where(Photo.item_id.in_(item_ids), Photo.deleted_at.is_(None))
        .order_by(Photo.position, Photo.created_at)
    )
    out: dict[str, list[Photo]] = {i: [] for i in item_ids}
    for p in rows:
        out[p.item_id].append(p)
    return out


def items_with_photos(db: Session, items: list[Item]) -> list[dict]:
    photos = photos_for(db, [i.id for i in items])
    return [item_out(i, photos.get(i.id, [])) for i in items]


def item_counts(db: Session) -> dict[str, int]:
    rows = db.execute(
        select(Item.location_id, func.count()).where(Item.deleted_at.is_(None)).group_by(Item.location_id)
    )
    return {loc_id: n for loc_id, n in rows if loc_id}


def path_out(db: Session, loc: Location | None) -> list[dict]:
    return [
        {"id": p.id, "number": p.number, "number_label": loc_svc.format_number(p.number), "name": p.name,
         "type_id": p.type_id}
        for p in loc_svc.path(db, loc)
    ]
