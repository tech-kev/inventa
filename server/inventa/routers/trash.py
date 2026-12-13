"""Trash: list, restore and finally delete removed items and locations."""

from __future__ import annotations

from datetime import timedelta

from fastapi import APIRouter, Depends
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import auth
from ..db import get_db
from ..models import Item, Location, User
from ..serializers import ts
from ..services import inventory as inv
from ..services import locations as loc_svc
from ..services import trash

router = APIRouter(prefix="/api/trash", tags=["trash"])


def _deleted(db: Session, model, obj_id: str):
    obj = db.get(model, obj_id)
    if obj is None or obj.deleted_at is None:
        raise inv.not_found("Eintrag im Papierkorb")
    return obj


@router.get("")
def list_trash(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    days = trash.retention_days(db)
    items = db.scalars(select(Item).where(Item.deleted_at.is_not(None)).order_by(Item.deleted_at.desc())).all()
    locs = db.scalars(select(Location).where(Location.deleted_at.is_not(None)).order_by(Location.deleted_at.desc())).all()
    user_ids = {o.updated_by for o in [*items, *locs] if o.updated_by}
    names = {u.id: u.display_name for u in db.scalars(select(User).where(User.id.in_(user_ids)))} if user_ids else {}

    def meta(obj) -> dict:
        return {
            "deleted_at": ts(obj.deleted_at),
            "deleted_by_name": names.get(obj.updated_by),
            "purge_at": ts(obj.deleted_at + timedelta(days=days)),
        }

    def where(loc_id: str | None) -> str:
        return loc_svc.path_text(db, db.get(Location, loc_id)) if loc_id else ""

    out_items = []
    for item in items:
        photos = trash.item_photos(db, item)
        out_items.append({
            "id": item.id,
            "name": item.name,
            "category": item.category,
            "quantity": item.quantity,
            "status": item.status,
            "photo_id": photos[0].id if photos else None,
            "location": where(item.location_id or item.previous_location_id),
            **meta(item),
        })
    out_locs = [{
        "id": loc.id,
        "number_label": loc_svc.format_number(loc.number),
        "name": loc.name,
        "label": loc_svc.label(loc),
        "type_id": loc.type_id,
        "parent": where(loc.parent_id),
        **meta(loc),
    } for loc in locs]
    return {"retention_days": days, "items": out_items, "locations": out_locs}


@router.post("/items/{item_id}/restore")
def restore_item(item_id: str, p: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    trash.restore_item(db, p.user.id, _deleted(db, Item, item_id))
    db.commit()
    return {"ok": True}


@router.post("/locations/{loc_id}/restore")
def restore_location(loc_id: str, p: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    trash.restore_location(db, p.user.id, _deleted(db, Location, loc_id))
    db.commit()
    return {"ok": True}


@router.delete("/items/{item_id}")
def purge_item(item_id: str, _: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    trash.purge_item(db, _deleted(db, Item, item_id))
    db.commit()
    return {"ok": True}


@router.delete("/locations/{loc_id}")
def purge_location(loc_id: str, _: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    trash.purge_location(db, _deleted(db, Location, loc_id))
    db.commit()
    return {"ok": True}


@router.delete("")
def empty_trash(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    n = trash.purge(db)
    db.commit()
    return {"ok": True, "purged": n}
