"""Trash: deleted items and locations stay soft-deleted for a while, can be
restored, and are removed for good after `trash_days` (housekeeping job).

Purged rows are gone from the database. Clients received their tombstone when
they were deleted, so the purge itself needs no sync message.
"""

from __future__ import annotations

from datetime import timedelta

from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import settings_store as st
from ..models import ActivityLog, AiSuggestion, Item, Location, Photo, utcnow
from . import activity, images
from . import locations as loc_svc


def retention_days(db: Session) -> int:
    return int(st.get(db, "trash_days"))


def live_location_id(db: Session, location_id: str | None) -> str | None:
    """`location_id` if it still exists, else its nearest live ancestor (None = top level)."""
    seen: set[str] = set()
    while location_id and location_id not in seen:
        seen.add(location_id)
        loc = db.get(Location, location_id)
        if loc is None:
            return None
        if loc.deleted_at is None:
            return loc.id
        location_id = loc.parent_id
    return None


def item_photos(db: Session, item: Item) -> list[Photo]:
    """Photos deleted together with the item (same timestamp), main photo first."""
    return list(db.scalars(
        select(Photo)
        .where(Photo.item_id == item.id, Photo.deleted_at == item.deleted_at, Photo.original_path.is_not(None))
        .order_by(Photo.position, Photo.created_at)
    ))


# --- restore ---------------------------------------------------------------------


def restore_item(db: Session, user_id: str, item: Item) -> None:
    for p in item_photos(db, item):
        p.deleted_at = None
        p.updated_by = user_id
    item.deleted_at = None
    item.location_id = live_location_id(db, item.location_id)
    if item.previous_location_id:
        item.previous_location_id = live_location_id(db, item.previous_location_id)
    item.updated_by = user_id
    loc = db.get(Location, item.location_id) if item.location_id else None
    activity.log(db, user_id, "restored", "item", item.id, item.name or "Gegenstand",
                 {"location": loc_svc.label(loc) if loc else None})


def restore_location(db: Session, user_id: str, loc: Location) -> None:
    old_parent = loc.parent_id
    loc.deleted_at = None
    loc.parent_id = live_location_id(db, old_parent)
    loc.updated_by = user_id
    # Contents moved up to the parent on delete come back, as long as nobody moved them since.
    log = db.scalar(
        select(ActivityLog)
        .where(ActivityLog.entity_type == "location", ActivityLog.entity_id == loc.id, ActivityLog.action == "deleted")
        .order_by(ActivityLog.id.desc())
        .limit(1)
    )
    moved = log.data if log is not None and isinstance(log.data, dict) else {}
    if moved:
        parent = moved.get("parent")
        for child in _live(db, Location, moved.get("locations")):
            if child.parent_id == parent:
                try:
                    loc_svc.check_parent(db, child.id, loc.id)
                except loc_svc.CycleError:
                    continue
                child.parent_id = loc.id
                child.updated_by = user_id
        for item in _live(db, Item, moved.get("items")):
            if item.location_id == parent and item.checked_out_at is None:
                item.location_id = loc.id
                item.updated_by = user_id
        for item in _live(db, Item, moved.get("previous")):
            if item.previous_location_id == parent and item.checked_out_at is not None:
                item.previous_location_id = loc.id
                item.updated_by = user_id
    activity.log(db, user_id, "restored", "location", loc.id, loc_svc.label(loc))


def _live(db: Session, model, ids) -> list:
    if not ids:
        return []
    return list(db.scalars(select(model).where(model.id.in_(list(ids)), model.deleted_at.is_(None))))


# --- purge -----------------------------------------------------------------------


def purge_item(db: Session, item: Item) -> None:
    for p in db.scalars(select(Photo).where(Photo.item_id == item.id)):
        images.delete_files(p.original_path, p.thumb_path, p.ai_path)
        db.delete(p)
    for s in db.scalars(select(AiSuggestion).where(AiSuggestion.item_id == item.id)):
        db.delete(s)
    db.delete(item)
    db.flush()


def purge_location(db: Session, loc: Location) -> None:
    """Rows still pointing at the location (trashed items and locations) move up to its parent."""
    up = loc.parent_id
    for item in db.scalars(select(Item).where(Item.location_id == loc.id)):
        item.location_id = up
    for item in db.scalars(select(Item).where(Item.previous_location_id == loc.id)):
        item.previous_location_id = up
    for child in db.scalars(select(Location).where(Location.parent_id == loc.id)):
        child.parent_id = up
    for p in db.scalars(select(Photo).where(Photo.location_id == loc.id)):
        if p.item_id:
            p.location_id = None
        else:
            images.delete_files(p.original_path, p.thumb_path, p.ai_path)
            db.delete(p)
    db.flush()
    db.delete(loc)
    db.flush()


def purge(db: Session, older_than=None) -> int:
    """Remove trashed items and locations for good (all, or those deleted before `older_than`)."""
    n = 0
    for model, fn in ((Item, purge_item), (Location, purge_location)):
        stmt = select(model).where(model.deleted_at.is_not(None))
        if older_than is not None:
            stmt = stmt.where(model.deleted_at < older_than)
        for obj in db.scalars(stmt.order_by(model.deleted_at)).all():
            fn(db, obj)
            n += 1
    return n


def purge_expired(db: Session) -> int:
    return purge(db, utcnow() - timedelta(days=retention_days(db)))
