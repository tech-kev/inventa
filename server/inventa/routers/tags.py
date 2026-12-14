"""Tag URLs (/t/{token}), Android App Links and NFC support."""

from __future__ import annotations

import re
from urllib.parse import quote

from fastapi import APIRouter, Depends, HTTPException, Request
from fastapi.responses import JSONResponse, RedirectResponse
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import auth, security
from .. import settings_store as st
from ..db import get_db
from ..models import Location
from ..serializers import location_out, path_out
from ..services import activity
from ..services import inventory as inv
from ..services import locations as loc_svc

router = APIRouter(tags=["tags"])

UID_RE = re.compile(r"^[0-9A-F]{8,20}$")


def tag_url(db: Session, token: str) -> str:
    return f"{st.public_base_url(db)}/t/{token}"


@router.get("/t/{token}", include_in_schema=False)
def open_tag(token: str, request: Request, db: Session = Depends(get_db)):
    """Browser entry point for scanned tags. Reveals nothing without login."""
    principal = auth.resolve(request, db)
    if principal is None:
        # Encoded on purpose: proxies with exploit filters (e.g. Nginx Proxy Manager
        # "Block Common Exploits") reject query strings like "next=/t/…" with 403.
        return RedirectResponse(f"/login?next={quote(f'/t/{token}', safe='')}", status_code=303)
    loc = None
    if security.is_base62(token) and len(token) <= 32:
        loc = db.scalar(select(Location).where(Location.tag_token == token, Location.deleted_at.is_(None)))
    if loc is None:
        return RedirectResponse("/orte?tag=unbekannt", status_code=303)
    return RedirectResponse(f"/orte/{loc.id}", status_code=303)


@router.get("/.well-known/assetlinks.json", include_in_schema=False)
def assetlinks(db: Session = Depends(get_db)):
    package = st.get(db, "app_package_name")
    fingerprints = st.get(db, "app_cert_fingerprints") or []
    if not package or not fingerprints:
        return JSONResponse([])
    return JSONResponse(
        [
            {
                "relation": ["delegate_permission/common.handle_all_urls"],
                "target": {"namespace": "android_app", "package_name": package,
                           "sha256_cert_fingerprints": fingerprints},
            }
        ]
    )


@router.get("/api/tags/{token}")
def resolve_tag(token: str, _: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    loc = db.scalar(select(Location).where(Location.tag_token == token, Location.deleted_at.is_(None)))
    if loc is None:
        raise HTTPException(404, "Unbekannter Tag.")
    return {**location_out(loc), "path": path_out(db, loc)}


def _nfc_info(db: Session, loc: Location) -> dict:
    return {
        "location_id": loc.id,
        "url": tag_url(db, loc.tag_token),
        "write_protect": bool(st.get(db, "nfc_write_protect")),
        # NTAG21x PWD (4 bytes) and PACK (2 bytes), hex. Only for authenticated apps.
        "password_hex": security.nfc_password().hex().upper(),
        "legacy_password_hex": security.legacy_nfc_password(loc.tag_token).hex().upper(),
        "pack_hex": security.NFC_PACK.hex().upper(),
    }


@router.get("/api/locations/{loc_id}/nfc")
def nfc_info(loc_id: str, _: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    return _nfc_info(db, inv.get_location(db, loc_id))


@router.get("/api/nfc/password")
def nfc_password_for_token(token: str, _: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    """Legacy per-tag password of a tag that carries `token` – needed to rewrite
    a tag protected before the server-wide password existed.

    Also works for tokens the server has not seen yet (offline-created
    locations), because the password is derived from the token alone.
    """
    if not security.is_base62(token) or len(token) > 32:
        raise HTTPException(422, "Ungültiger Token.")
    return {"password_hex": security.legacy_nfc_password(token).hex().upper(),
            "pack_hex": security.NFC_PACK.hex().upper()}


@router.get("/api/nfc/uid/{uid}")
def lookup_uid(uid: str, _: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    uid = uid.upper().replace(":", "")
    loc = db.scalar(select(Location).where(Location.nfc_uid == uid, Location.deleted_at.is_(None)))
    if loc is None:
        raise HTTPException(404, "Kein Ort mit diesem Tag.")
    return {**location_out(loc), "path": path_out(db, loc)}


class NfcWritten(BaseModel):
    uid: str = Field(min_length=8, max_length=32)
    protected: bool = False


@router.post("/api/locations/{loc_id}/nfc")
def nfc_written(loc_id: str, body: NfcWritten, p: auth.Principal = Depends(auth.current),
                db: Session = Depends(get_db)):
    """The app reports the chip UID after writing. A UID moves to the new location."""
    loc = inv.get_location(db, loc_id)
    uid = body.uid.upper().replace(":", "")
    if not UID_RE.match(uid):
        raise HTTPException(422, "Ungültige Chip-UID.")
    previous = None
    for other in db.scalars(select(Location).where(Location.nfc_uid == uid, Location.id != loc.id)):
        previous = other
        other.nfc_uid = None
        other.updated_by = p.user.id
    loc.nfc_uid = uid
    loc.updated_by = p.user.id
    activity.log(db, p.user.id, "tag_written", "location", loc.id, loc_svc.label(loc),
                 {"uid": uid, "protected": body.protected, "previous": previous.id if previous else None})
    db.commit()
    return {**location_out(loc), "previous_location_id": previous.id if previous else None}
