"""Domain operations on locations and items, shared by the web API and sync."""

from __future__ import annotations

from fastapi import HTTPException
from sqlalchemy import select
from sqlalchemy.orm import Session

from ..models import Item, Location, LocationType, Photo, Tag, utcnow
from . import activity
from . import locations as loc_svc

ITEM_STATUSES = {"new", "ai_pending", "suggested", "confirmed"}


def not_found(what: str = "Eintrag") -> HTTPException:
    return HTTPException(404, f"{what} nicht gefunden.")


def get_location(db: Session, loc_id: str, include_deleted: bool = False) -> Location:
    loc = db.get(Location, loc_id)
    if loc is None or (loc.deleted_at is not None and not include_deleted):
        raise not_found("Ort")
    return loc


def get_item(db: Session, item_id: str, include_deleted: bool = False) -> Item:
    item = db.get(Item, item_id)
    if item is None or (item.deleted_at is not None and not include_deleted):
        raise not_found("Gegenstand")
    return item


def validate_type(db: Session, type_id: str | None) -> None:
    if type_id is None:
        return
    t = db.get(LocationType, type_id)
    if t is None or t.deleted_at is not None:
        raise HTTPException(422, "Unbekannter Ort-Typ.")


def validate_parent(db: Session, loc_id: str | None, parent_id: str | None) -> None:
    if parent_id is None:
        return
    get_location(db, parent_id)
    if loc_id:
        try:
            loc_svc.check_parent(db, loc_id, parent_id)
        except loc_svc.CycleError as e:
            raise HTTPException(409, str(e)) from e


def create_location(db: Session, user_id: str, data: dict) -> Location:
    validate_type(db, data.get("type_id"))
    validate_parent(db, data.get("id"), data.get("parent_id"))
    token = data.get("tag_token") or loc_svc.new_tag_token()
    if db.scalar(select(Location.id).where(Location.tag_token == token)):
        raise HTTPException(409, "Tag-Token bereits vergeben.")
    loc = Location(
        number=loc_svc.next_number(db),
        name=(data.get("name") or "").strip(),
        type_id=data.get("type_id"),
        parent_id=data.get("parent_id"),
        note=data.get("note") or "",
        tag_token=token,
        created_by=user_id,
        updated_by=user_id,
    )
    if data.get("id"):
        loc.id = data["id"]
    db.add(loc)
    db.flush()
    activity.log(db, user_id, "created", "location", loc.id, loc_svc.label(loc))
    return loc


def update_location(db: Session, user_id: str, loc: Location, data: dict) -> Location:
    if "type_id" in data:
        validate_type(db, data["type_id"])
        loc.type_id = data["type_id"]
    if "parent_id" in data and data["parent_id"] != loc.parent_id:
        move_location(db, user_id, loc, data["parent_id"])
    for field in ("name", "note"):
        if field in data and data[field] is not None:
            setattr(loc, field, data[field].strip() if field == "name" else data[field])
    if "photo_id" in data:
        loc.photo_id = data["photo_id"]
    loc.updated_by = user_id
    if db.is_modified(loc):
        activity.log(db, user_id, "updated", "location", loc.id, loc_svc.label(loc))
    return loc


def move_location(db: Session, user_id: str, loc: Location, parent_id: str | None) -> None:
    validate_parent(db, loc.id, parent_id)
    old = loc.parent_id
    loc.parent_id = parent_id
    loc.updated_by = user_id
    target = db.get(Location, parent_id) if parent_id else None
    activity.log(
        db, user_id, "moved", "location", loc.id,
        f"{loc_svc.label(loc)} → {loc_svc.label(target) if target else 'oberste Ebene'}",
        {"from": old, "to": parent_id},
    )


def delete_location(db: Session, user_id: str, loc: Location) -> None:
    """Soft delete. Contents move up to the parent so nothing gets lost."""
    now = utcnow()
    # What moved up is remembered in the log, so restoring from the trash can put it back.
    moved: dict[str, list[str]] = {"locations": [], "items": [], "previous": []}
    for child in db.scalars(select(Location).where(Location.parent_id == loc.id, Location.deleted_at.is_(None))):
        child.parent_id = loc.parent_id
        child.updated_by = user_id
        moved["locations"].append(child.id)
    for item in db.scalars(select(Item).where(Item.location_id == loc.id, Item.deleted_at.is_(None))):
        item.location_id = loc.parent_id
        item.updated_by = user_id
        moved["items"].append(item.id)
    for item in db.scalars(select(Item).where(Item.previous_location_id == loc.id, Item.deleted_at.is_(None))):
        item.previous_location_id = loc.parent_id
        item.updated_by = user_id
        moved["previous"].append(item.id)
    loc.deleted_at = now
    loc.updated_by = user_id
    loc.nfc_uid = None
    activity.log(db, user_id, "deleted", "location", loc.id, loc_svc.label(loc), {"parent": loc.parent_id, **moved})


def set_tags(db: Session, item: Item, names: list[str]) -> None:
    clean: list[str] = []
    seen = set()
    for n in names:
        n = " ".join(str(n).split())[:100]
        if n and n.lower() not in seen:
            seen.add(n.lower())
            clean.append(n)
    tags = []
    for n in clean:
        tag = db.scalar(select(Tag).where(Tag.name == n))
        if tag is None:
            tag = Tag(name=n)
            db.add(tag)
            db.flush()
        tags.append(tag)
    if {t.id for t in tags} != {t.id for t in item.tags}:
        item.tags = tags


def _clean_list(values) -> list[str]:
    out, seen = [], set()
    for v in values or []:
        v = " ".join(str(v).split())[:100]
        if v and v.lower() not in seen:
            seen.add(v.lower())
            out.append(v)
    return out


def create_item(db: Session, user_id: str, data: dict) -> Item:
    if data.get("location_id"):
        get_location(db, data["location_id"])
    item = Item(
        location_id=data.get("location_id"),
        name=(data.get("name") or "").strip(),
        description=data.get("description") or "",
        category=(data.get("category") or "").strip(),
        quantity=max(0, int(data["quantity"])) if data.get("quantity") is not None else 1,
        user_note=data.get("user_note") or "",
        status=data.get("status") if data.get("status") in ITEM_STATUSES else "new",
        synonyms=_clean_list(data.get("synonyms")),
        created_by=user_id,
        updated_by=user_id,
    )
    if data.get("id"):
        item.id = data["id"]
    db.add(item)
    db.flush()
    if data.get("tags"):
        set_tags(db, item, data["tags"])
    loc = db.get(Location, item.location_id) if item.location_id else None
    activity.log(db, user_id, "created", "item", item.id, item.name or "Gegenstand",
                 {"location": loc_svc.label(loc) if loc else None})
    return item


def update_item(db: Session, user_id: str, item: Item, data: dict) -> Item:
    if "location_id" in data and data["location_id"] != item.location_id:
        move_item(db, user_id, item, data["location_id"])
    changed = []
    for field in ("name", "description", "category", "user_note"):
        if field in data and data[field] is not None:
            value = data[field].strip() if field in ("name", "category") else data[field]
            if value != getattr(item, field):
                setattr(item, field, value)
                changed.append(field)
    if "quantity" in data and data["quantity"] is not None and max(0, int(data["quantity"])) != item.quantity:
        item.quantity = max(0, int(data["quantity"]))
        changed.append("quantity")
    if "synonyms" in data and data["synonyms"] is not None:
        synonyms = _clean_list(data["synonyms"])
        if synonyms != list(item.synonyms or []):
            item.synonyms = synonyms
            changed.append("synonyms")
    if "tags" in data and data["tags"] is not None:
        before = [t.name for t in item.tags]
        set_tags(db, item, data["tags"])
        if sorted(t.name for t in item.tags) != sorted(before):
            changed.append("tags")
    confirmed = False
    if data.get("status") in ITEM_STATUSES and data["status"] != item.status:
        confirmed = data["status"] == "confirmed"
        item.status = data["status"]
    item.updated_by = user_id
    if confirmed:
        activity.log(db, user_id, "confirmed", "item", item.id, item.name, {"fields": changed})
    elif changed:
        activity.log(db, user_id, "updated", "item", item.id, item.name, {"fields": changed})
    return item


def move_item(db: Session, user_id: str, item: Item, location_id: str | None) -> None:
    if item.checked_out_at is not None and location_id:
        # Moving a taken-out item somewhere puts it back there.
        checkin_item(db, user_id, item, location_id, move=True)
        return
    target = get_location(db, location_id) if location_id else None
    old = item.location_id
    item.location_id = location_id
    item.updated_by = user_id
    activity.log(
        db, user_id, "moved", "item", item.id,
        f"{item.name or 'Gegenstand'} → {loc_svc.label(target) if target else 'ohne Ort'}",
        {"from": old, "to": location_id},
    )


def checkout_item(db: Session, user_id: str, item: Item, reason: str = "", at=None) -> None:
    """Take an item out of its location. It leaves the location; the old one is remembered."""
    reason = " ".join((reason or "").split())[:300]
    if item.checked_out_at is not None:
        if reason != item.checkout_reason:
            item.checkout_reason = reason
            item.updated_by = user_id
        return
    loc = db.get(Location, item.location_id) if item.location_id else None
    item.checked_out_at = at or utcnow()
    item.checked_out_by = user_id
    item.checkout_reason = reason
    item.previous_location_id = item.location_id
    item.location_id = None
    item.updated_by = user_id
    activity.log(db, user_id, "checked_out", "item", item.id,
                 f"{item.name or 'Gegenstand'}{f': {reason}' if reason else ''}",
                 {"reason": reason or None, "location": loc_svc.label(loc) if loc else None})


def checkin_item(db: Session, user_id: str, item: Item, location_id: str | None = None,
                 move: bool = False) -> None:
    """Put an item back: into its previous location, or into `location_id` when `move` is set."""
    if item.checked_out_at is None:
        if move and location_id != item.location_id:
            move_item(db, user_id, item, location_id)
        return
    if move:
        target = get_location(db, location_id) if location_id else None
    else:
        target = db.get(Location, item.previous_location_id) if item.previous_location_id else None
        if target is not None and target.deleted_at is not None:
            target = None
    item.location_id = target.id if target else None
    item.previous_location_id = None
    item.checked_out_at = None
    item.checked_out_by = None
    item.checkout_reason = ""
    item.updated_by = user_id
    activity.log(db, user_id, "checked_in", "item", item.id,
                 f"{item.name or 'Gegenstand'} → {loc_svc.label(target) if target else 'ohne Ort'}",
                 {"to": item.location_id})


def delete_item(db: Session, user_id: str, item: Item) -> None:
    now = utcnow()
    item.deleted_at = now
    item.updated_by = user_id
    for p in db.scalars(select(Photo).where(Photo.item_id == item.id, Photo.deleted_at.is_(None))):
        p.deleted_at = now
        p.updated_by = user_id
    activity.log(db, user_id, "deleted", "item", item.id, item.name or "Gegenstand")
