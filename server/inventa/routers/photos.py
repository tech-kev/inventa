"""Photo upload and download."""

from __future__ import annotations

from fastapi import APIRouter, Depends, File, HTTPException, Query, Request, UploadFile
from fastapi.responses import FileResponse
from pydantic import BaseModel
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from .. import auth
from .. import settings_store as st
from ..db import get_db
from ..models import Item, Photo, utcnow
from ..serializers import photo_out
from ..services import activity, images
from ..services import inventory as inv

router = APIRouter(prefix="/api", tags=["photos"])

VARIANTS = {"original": "original_path", "thumb": "thumb_path", "ai": "ai_path"}


def _max_bytes(db: Session) -> int:
    return int(st.get(db, "max_upload_mb") or 25) * 1024 * 1024


async def _read_limited(stream, limit: int) -> bytes:
    chunks, total = [], 0
    async for chunk in stream:
        total += len(chunk)
        if total > limit:
            raise HTTPException(413, f"Das Bild ist größer als {limit // (1024 * 1024)} MB.")
        chunks.append(chunk)
    if total == 0:
        raise HTTPException(400, "Leere Datei.")
    return b"".join(chunks)


async def _upload_chunks(upload: UploadFile):
    while chunk := await upload.read(1024 * 1024):
        yield chunk


def _store(db: Session, photo: Photo, data: bytes) -> None:
    try:
        meta = images.store(
            photo.id, data, int(st.get(db, "ai_image_max_edge")), int(st.get(db, "ai_image_quality"))
        )
    except images.InvalidImage as e:
        raise HTTPException(422, str(e)) from e
    for k, v in meta.items():
        setattr(photo, k, v)
    photo.uploaded_at = utcnow()


def on_item_photo(db: Session, item: Item) -> None:
    """A photo makes a fresh item eligible for AI analysis."""
    if item.status == "new" and st.get(db, "ai_enabled"):
        item.status = "ai_pending"


def _next_position(db: Session, item_id: str) -> int:
    cur = db.scalar(select(func.max(Photo.position)).where(Photo.item_id == item_id, Photo.deleted_at.is_(None)))
    return 0 if cur is None else cur + 1


@router.post("/items/{item_id}/photos")
async def upload_item_photo(
    item_id: str,
    file: UploadFile = File(...),
    p: auth.Principal = Depends(auth.current),
    db: Session = Depends(get_db),
):
    item = inv.get_item(db, item_id)
    data = await _read_limited(_upload_chunks(file), _max_bytes(db))
    photo = Photo(item_id=item.id, position=_next_position(db, item.id), created_by=p.user.id, updated_by=p.user.id)
    db.add(photo)
    db.flush()
    _store(db, photo, data)
    on_item_photo(db, item)
    activity.log(db, p.user.id, "photo_added", "item", item.id, item.name)
    db.commit()
    return photo_out(photo)


@router.post("/locations/{loc_id}/photo")
async def upload_location_photo(
    loc_id: str,
    file: UploadFile = File(...),
    p: auth.Principal = Depends(auth.current),
    db: Session = Depends(get_db),
):
    loc = inv.get_location(db, loc_id)
    data = await _read_limited(_upload_chunks(file), _max_bytes(db))
    photo = Photo(location_id=loc.id, position=0, created_by=p.user.id, updated_by=p.user.id)
    db.add(photo)
    db.flush()
    _store(db, photo, data)
    if loc.photo_id:
        old = db.get(Photo, loc.photo_id)
        if old:
            old.deleted_at = utcnow()
    loc.photo_id = photo.id
    loc.updated_by = p.user.id
    db.commit()
    return photo_out(photo)


@router.put("/photos/{photo_id}")
async def put_photo(
    photo_id: str,
    request: Request,
    item_id: str | None = Query(default=None),
    location_id: str | None = Query(default=None),
    position: int | None = Query(default=None),
    p: auth.Principal = Depends(auth.current),
    db: Session = Depends(get_db),
):
    """Idempotent raw upload used by the app.

    The photo row normally exists already (created via sync push); otherwise
    item_id or location_id must be given. Re-uploading identical bytes is a
    no-op; different bytes for an uploaded photo are rejected.
    """
    data = await _read_limited(request.stream(), _max_bytes(db))
    digest = images.sha256(data)
    photo = db.get(Photo, photo_id)
    if photo is not None and photo.uploaded_at is not None:
        if photo.sha256 == digest:
            return photo_out(photo)
        raise HTTPException(409, "Für dieses Foto wurde bereits ein anderes Bild hochgeladen.")
    if photo is None:
        if not item_id and not location_id:
            raise HTTPException(404, "Foto unbekannt. item_id oder location_id angeben.")
        if item_id:
            inv.get_item(db, item_id)
        if location_id:
            inv.get_location(db, location_id)
        photo = Photo(
            id=photo_id,
            item_id=item_id,
            location_id=location_id,
            position=position if position is not None else (_next_position(db, item_id) if item_id else 0),
            created_by=p.user.id,
            updated_by=p.user.id,
        )
        db.add(photo)
        db.flush()
    _store(db, photo, data)
    photo.updated_by = p.user.id
    if photo.item_id:
        item = db.get(Item, photo.item_id)
        if item and item.deleted_at is None:
            on_item_photo(db, item)
    db.commit()
    return photo_out(photo)


@router.get("/photos/{photo_id}/{variant}")
def get_photo(photo_id: str, variant: str, _: auth.Principal = Depends(auth.current),
              db: Session = Depends(get_db)):
    if variant not in VARIANTS:
        raise HTTPException(404, "Unbekannte Variante.")
    photo = db.get(Photo, photo_id)
    rel = getattr(photo, VARIANTS[variant], None) if photo else None
    db.close()  # release the read transaction before streaming
    if not rel:
        raise HTTPException(404, "Foto nicht gefunden.")
    path = images.abs_path(rel)
    if not path.exists():
        raise HTTPException(404, "Fotodatei fehlt.")
    # Photo content never changes for a given id.
    return FileResponse(path, headers={"Cache-Control": "private, max-age=31536000, immutable"})


class PhotoPatch(BaseModel):
    position: int


@router.patch("/photos/{photo_id}")
def update_photo(photo_id: str, body: PhotoPatch, p: auth.Principal = Depends(auth.current),
                 db: Session = Depends(get_db)):
    """Reorder; position 0 makes it the main photo, the others shift."""
    photo = db.get(Photo, photo_id)
    if photo is None or photo.deleted_at or not photo.item_id:
        raise HTTPException(404, "Foto nicht gefunden.")
    siblings = db.scalars(
        select(Photo).where(Photo.item_id == photo.item_id, Photo.deleted_at.is_(None), Photo.id != photo.id)
        .order_by(Photo.position, Photo.created_at)
    ).all()
    ordered = list(siblings)
    ordered.insert(max(0, min(body.position, len(ordered))), photo)
    for i, ph in enumerate(ordered):
        if ph.position != i:
            ph.position = i
            ph.updated_by = p.user.id
    db.commit()
    return photo_out(photo)


@router.delete("/photos/{photo_id}")
def delete_photo(photo_id: str, p: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    photo = db.get(Photo, photo_id)
    if photo is None or photo.deleted_at:
        raise HTTPException(404, "Foto nicht gefunden.")
    photo.deleted_at = utcnow()
    photo.updated_by = p.user.id
    db.commit()
    return {"ok": True}
