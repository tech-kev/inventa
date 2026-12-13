"""Items, search and activity history."""

from __future__ import annotations

from typing import Literal

from fastapi import APIRouter, Depends, HTTPException, Query
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import auth
from ..db import get_db
from ..models import ActivityLog, AiSuggestion, Item, Location, User
from ..serializers import (
    item_out,
    items_with_photos,
    location_out,
    path_out,
    suggestion_out,
    ts,
)
from ..services import inventory as inv
from ..services import locations as loc_svc
from ..services import search as search_svc

router = APIRouter(prefix="/api", tags=["items"])


class ItemIn(BaseModel):
    id: str | None = None
    location_id: str | None = None
    name: str = Field(default="", max_length=300)
    description: str = ""
    category: str = Field(default="", max_length=100)
    quantity: int = Field(default=1, ge=0)
    user_note: str = ""
    tags: list[str] = []
    synonyms: list[str] = []


class ItemPatch(BaseModel):
    location_id: str | None = None
    name: str | None = Field(default=None, max_length=300)
    description: str | None = None
    category: str | None = Field(default=None, max_length=100)
    quantity: int | None = Field(default=None, ge=0)
    user_note: str | None = None
    tags: list[str] | None = None
    synonyms: list[str] | None = None
    status: str | None = None


class MoveIn(BaseModel):
    item_ids: list[str] = []
    location_ids: list[str] = []
    target_id: str | None


def _with_path(db: Session, items: list[Item]) -> list[dict]:
    out = items_with_photos(db, items)
    pending = [i.id for i in items if i.status == "suggested"]
    sugg: dict[str, AiSuggestion] = {}
    if pending:
        for s in db.scalars(select(AiSuggestion).where(AiSuggestion.item_id.in_(pending), AiSuggestion.deleted_at.is_(None))
                            .order_by(AiSuggestion.created_at)):
            sugg[s.item_id] = s
    for d in out:
        s = sugg.get(d["id"])
        d["suggestion"] = suggestion_out(s) if s else None
    out_by = {i.checked_out_by for i in items if i.checked_out_by}
    names = {u.id: u.display_name for u in db.scalars(select(User).where(User.id.in_(out_by)))} if out_by else {}
    cache: dict[str, list] = {}
    for d in out:
        d["checked_out_by_name"] = names.get(d["checked_out_by"]) if d["checked_out_by"] else None
        for key, lid in (("path", d["location_id"]), ("previous_path", d["previous_location_id"])):
            if lid and lid not in cache:
                loc = db.get(Location, lid)
                cache[lid] = path_out(db, loc) if loc is not None and loc.deleted_at is None else []
            d[key] = cache.get(lid, [])
    return out


@router.get("/items")
def list_items(
    location_id: str | None = None,
    status: str | None = None,
    unplaced: bool = False,
    checked_out: bool | None = None,
    limit: int = Query(default=60, le=500),
    offset: int = 0,
    _: auth.Principal = Depends(auth.current),
    db: Session = Depends(get_db),
):
    """`unplaced` = items without a location that are not taken out; `checked_out` filters taken-out items."""
    stmt = select(Item).where(Item.deleted_at.is_(None))
    order = Item.created_at.desc()
    if location_id:
        stmt = stmt.where(Item.location_id == location_id)
    if status:
        stmt = stmt.where(Item.status.in_(status.split(",")))
    if unplaced:
        stmt = stmt.where(Item.location_id.is_(None), Item.checked_out_at.is_(None))
    if checked_out is True:
        stmt = stmt.where(Item.checked_out_at.is_not(None))
        order = Item.checked_out_at.desc()
    elif checked_out is False:
        stmt = stmt.where(Item.checked_out_at.is_(None))
    items = db.scalars(stmt.order_by(order).limit(limit).offset(offset)).all()
    return _with_path(db, list(items))


@router.get("/counts")
def counts(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    """Badges for the navigation: inbox, items without location, taken-out items."""
    from sqlalchemy import func

    def n(*where) -> int:
        return db.scalar(select(func.count()).select_from(Item).where(Item.deleted_at.is_(None), *where)) or 0

    return {
        "inbox": n(Item.status == "suggested"),
        "unplaced": n(Item.location_id.is_(None), Item.checked_out_at.is_(None)),
        "checked_out": n(Item.checked_out_at.is_not(None)),
    }


@router.get("/items/{item_id}")
def get_item(item_id: str, _: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    item = inv.get_item(db, item_id)
    out = _with_path(db, [item])[0]
    sugg = db.scalars(
        select(AiSuggestion).where(AiSuggestion.item_id == item.id, AiSuggestion.deleted_at.is_(None))
        .order_by(AiSuggestion.created_at.desc()).limit(1)
    ).first()
    out["suggestion"] = suggestion_out(sugg) if sugg else None
    return out


@router.post("/items")
def create_item(body: ItemIn, p: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    if body.id and db.get(Item, body.id):
        raise HTTPException(409, "Gegenstand existiert bereits.")
    item = inv.create_item(db, p.user.id, body.model_dump())
    db.commit()
    return item_out(item, [])


@router.patch("/items/{item_id}")
def update_item(item_id: str, body: ItemPatch, p: auth.Principal = Depends(auth.current),
                db: Session = Depends(get_db)):
    item = inv.get_item(db, item_id)
    inv.update_item(db, p.user.id, item, body.model_dump(exclude_unset=True))
    db.commit()
    return _with_path(db, [item])[0]


@router.delete("/items/{item_id}")
def delete_item(item_id: str, p: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    item = inv.get_item(db, item_id)
    inv.delete_item(db, p.user.id, item)
    db.commit()
    return {"ok": True}


class CheckoutIn(BaseModel):
    reason: str = Field(default="", max_length=300)


class CheckinIn(BaseModel):
    # Omitted: back to the previous location. Given (also null = without location): put it there.
    location_id: str | None = None


@router.post("/items/{item_id}/checkout")
def checkout(item_id: str, body: CheckoutIn, p: auth.Principal = Depends(auth.current),
             db: Session = Depends(get_db)):
    item = inv.get_item(db, item_id)
    inv.checkout_item(db, p.user.id, item, body.reason)
    db.commit()
    return _with_path(db, [item])[0]


@router.post("/items/{item_id}/checkin")
def checkin(item_id: str, body: CheckinIn, p: auth.Principal = Depends(auth.current),
            db: Session = Depends(get_db)):
    item = inv.get_item(db, item_id)
    inv.checkin_item(db, p.user.id, item, body.location_id, move="location_id" in body.model_fields_set)
    db.commit()
    return _with_path(db, [item])[0]


@router.post("/move")
def move(body: MoveIn, p: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    """Move items and/or locations into a target location (None = top level).

    Returns the previous parents so the client can offer undo.
    """
    if body.target_id:
        inv.get_location(db, body.target_id)
    previous = {"items": {}, "locations": {}}
    for item_id in body.item_ids:
        item = inv.get_item(db, item_id)
        previous["items"][item.id] = item.location_id
        if item.location_id != body.target_id:
            inv.move_item(db, p.user.id, item, body.target_id)
    for loc_id in body.location_ids:
        loc = inv.get_location(db, loc_id)
        previous["locations"][loc.id] = loc.parent_id
        if loc.parent_id != body.target_id:
            inv.move_location(db, p.user.id, loc, body.target_id)
    db.commit()
    return {"previous": previous}


@router.get("/items/{item_id}/history")
def item_history(item_id: str, _: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    rows = db.scalars(
        select(ActivityLog).where(ActivityLog.entity_type == "item", ActivityLog.entity_id == item_id)
        .order_by(ActivityLog.created_at.desc()).limit(100)
    ).all()
    names = {u.id: u.display_name for u in db.scalars(select(User))}
    return [
        {"id": r.id, "action": r.action, "summary": r.summary, "user": names.get(r.user_id),
         "created_at": ts(r.created_at)}
        for r in rows
    ]


@router.get("/search")
def search(
    q: str = "",
    limit: int = Query(default=50, le=200),
    category: list[str] = Query(default=[]),
    area: list[str] = Query(default=[]),
    status: Literal["confirmed", "open"] | None = None,
    since_days: int | None = Query(default=None, ge=1, le=3650),
    location_id: str | None = None,
    _: auth.Principal = Depends(auth.current),
    db: Session = Depends(get_db),
):
    """Full-text search with optional filters. Filters alone list the newest matching items."""
    f = search_svc.ItemFilter(categories=[c for c in category if c], area_ids=[a for a in area if a],
                              status=status, since_days=since_days, location_id=location_id)
    ids = search_svc.filtered_items(db, q, f, limit=limit)
    items = {i.id: i for i in db.scalars(select(Item).where(Item.id.in_(ids)))}
    ordered = [items[i] for i in ids if i in items]
    locs = search_svc.search_locations(db, q, limit=10)
    scope = set(f.area_ids) | ({f.location_id} if f.location_id else set())
    if scope:
        allowed = loc_svc.descendant_ids(db, scope)
        locs = [loc for loc in locs if loc.id in allowed]
    return {
        "items": _with_path(db, ordered),
        "locations": [{**location_out(loc), "path": path_out(db, loc)} for loc in locs],
    }


@router.get("/categories")
def categories(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    """Categories in use, most frequent first."""
    return search_svc.categories(db)


@router.get("/recent")
def recent(limit: int = Query(default=24, le=100), _: auth.Principal = Depends(auth.current),
           db: Session = Depends(get_db)):
    items = db.scalars(
        select(Item).where(Item.deleted_at.is_(None)).order_by(Item.created_at.desc()).limit(limit)
    ).all()
    return _with_path(db, list(items))


@router.get("/inbox/count")
def inbox_count(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    from sqlalchemy import func

    n = db.scalar(select(func.count()).select_from(Item).where(Item.deleted_at.is_(None), Item.status == "suggested"))
    return {"count": n}
