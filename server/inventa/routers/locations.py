"""Locations and location types."""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from .. import auth
from ..db import get_db
from ..models import Item, Location, LocationType, utcnow
from ..serializers import item_counts, location_out, path_out, type_out
from ..services import inventory as inv

router = APIRouter(prefix="/api", tags=["locations"])


def _with_path(db, items):
    from .items import _with_path as with_path

    return with_path(db, items)


# --- types ----------------------------------------------------------------------


class TypeIn(BaseModel):
    name: str = Field(min_length=1, max_length=64)
    icon: str = Field(default="package", max_length=64)
    color: str = Field(default="#64748b", pattern=r"^#[0-9a-fA-F]{6}$")
    position: int | None = None


class TypePatch(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=64)
    icon: str | None = Field(default=None, max_length=64)
    color: str | None = Field(default=None, pattern=r"^#[0-9a-fA-F]{6}$")
    position: int | None = None


@router.get("/location-types")
def list_types(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    rows = db.scalars(
        select(LocationType).where(LocationType.deleted_at.is_(None)).order_by(LocationType.position, LocationType.name)
    )
    return [type_out(t) for t in rows]


@router.post("/location-types")
def create_type(body: TypeIn, p: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    pos = body.position
    if pos is None:
        pos = (db.scalar(select(func.max(LocationType.position))) or 0) + 1
    t = LocationType(name=body.name.strip(), icon=body.icon, color=body.color, position=pos,
                     created_by=p.user.id, updated_by=p.user.id)
    db.add(t)
    db.commit()
    return type_out(t)


@router.patch("/location-types/{type_id}")
def update_type(type_id: str, body: TypePatch, p: auth.Principal = Depends(auth.admin),
                db: Session = Depends(get_db)):
    t = db.get(LocationType, type_id)
    if t is None or t.deleted_at:
        raise inv.not_found("Ort-Typ")
    for k, v in body.model_dump(exclude_unset=True).items():
        if v is not None:
            setattr(t, k, v.strip() if k == "name" else v)
    t.updated_by = p.user.id
    db.commit()
    return type_out(t)


@router.delete("/location-types/{type_id}")
def delete_type(type_id: str, p: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    t = db.get(LocationType, type_id)
    if t is None or t.deleted_at:
        raise inv.not_found("Ort-Typ")
    for loc in db.scalars(select(Location).where(Location.type_id == type_id)):
        loc.type_id = None
        loc.updated_by = p.user.id
    t.deleted_at = utcnow()
    t.updated_by = p.user.id
    db.commit()
    return {"ok": True}


# --- locations ------------------------------------------------------------------


class LocationIn(BaseModel):
    id: str | None = None
    name: str = Field(default="", max_length=200)
    type_id: str | None = None
    parent_id: str | None = None
    note: str = ""


class LocationPatch(BaseModel):
    name: str | None = Field(default=None, max_length=200)
    type_id: str | None = None
    parent_id: str | None = None
    note: str | None = None
    photo_id: str | None = None


@router.get("/locations")
def list_locations(_: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    """Flat list of all locations with direct item counts; the client builds the tree."""
    counts = item_counts(db)
    rows = db.scalars(select(Location).where(Location.deleted_at.is_(None)).order_by(Location.number))
    return [{**location_out(loc), "item_count": counts.get(loc.id, 0)} for loc in rows]


@router.get("/locations/{loc_id}")
def get_location(loc_id: str, _: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    loc = inv.get_location(db, loc_id)
    counts = item_counts(db)
    children = db.scalars(
        select(Location).where(Location.parent_id == loc.id, Location.deleted_at.is_(None)).order_by(Location.number)
    ).all()
    items = db.scalars(
        select(Item).where(Item.location_id == loc.id, Item.deleted_at.is_(None)).order_by(Item.created_at.desc())
    ).all()
    return {
        **location_out(loc),
        "item_count": counts.get(loc.id, 0),
        "path": path_out(db, loc),
        "children": [{**location_out(c), "item_count": counts.get(c.id, 0)} for c in children],
        "items": _with_path(db, list(items)),
    }


@router.post("/locations")
def create_location(body: LocationIn, p: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    if body.id and db.get(Location, body.id):
        raise HTTPException(409, "Ort existiert bereits.")
    loc = inv.create_location(db, p.user.id, body.model_dump())
    db.commit()
    return location_out(loc)


@router.patch("/locations/{loc_id}")
def update_location(loc_id: str, body: LocationPatch, p: auth.Principal = Depends(auth.current),
                    db: Session = Depends(get_db)):
    loc = inv.get_location(db, loc_id)
    inv.update_location(db, p.user.id, loc, body.model_dump(exclude_unset=True))
    db.commit()
    return location_out(loc)


@router.delete("/locations/{loc_id}")
def delete_location(loc_id: str, p: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    loc = inv.get_location(db, loc_id)
    inv.delete_location(db, p.user.id, loc)
    db.commit()
    return {"ok": True}
