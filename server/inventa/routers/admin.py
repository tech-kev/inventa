"""Admin area: settings, users, devices, activity log, conflicts, system info."""

from __future__ import annotations

from datetime import UTC, datetime
from typing import Any

from fastapi import APIRouter, Depends, HTTPException, Query
from pydantic import BaseModel, Field
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from .. import auth, config, security
from .. import settings_store as st
from ..db import get_db
from ..models import ActivityLog, AuthSession, Device, Item, Location, OidcIdentity, Photo, SyncConflict, User, utcnow
from ..serializers import ts, user_out
from .auth_routes import normalize_base_url, validate_password, validate_username
from .oidc_routes import unlink_identity

router = APIRouter(prefix="/api/admin", tags=["admin"])


# --- settings -------------------------------------------------------------------

# Validators per settings key: (type, min, max) or a callable.
_INT = {
    "max_upload_mb": (1, 500),
    "ai_image_max_edge": (256, 4096),
    "ai_image_quality": (30, 100),
    "ai_images_per_request": (1, 32),
    "ai_trigger_idle_minutes": (1, 1440),
    "ai_trigger_count": (1, 500),
    "ai_url_validity_hours": (1, 336),
    "ai_max_attempts": (1, 10),
    "backup_keep": (1, 365),
    "backup_hour": (0, 23),
    "trash_days": (1, 365),
}
_FLOAT = {"ai_monthly_budget_usd": (0, 10000), "ai_confirm_threshold": (0, 1)}
_BOOL = {"ai_enabled", "ai_batch_enabled", "nfc_write_protect"}
_STR = {"ai_model": 200, "ai_prompt": 20000, "app_package_name": 200, "label_template": 64}


def _validate_setting(key: str, value: Any) -> Any:
    if key == "base_url":
        return normalize_base_url(str(value))
    if key == "ai_trigger":
        if value not in ("auto", "manual"):
            raise HTTPException(422, "Auslöser muss 'auto' oder 'manual' sein.")
        return value
    if key == "app_cert_fingerprints":
        if not isinstance(value, list):
            raise HTTPException(422, "Fingerprints als Liste angeben.")
        out = []
        for fp in value:
            fp = str(fp).strip().upper().replace(" ", "")
            if not fp:
                continue
            hexpart = fp.replace(":", "")
            if len(hexpart) != 64 or any(c not in "0123456789ABCDEF" for c in hexpart):
                raise HTTPException(422, f"Ungültiger SHA-256-Fingerprint: {fp}")
            out.append(":".join(hexpart[i:i + 2] for i in range(0, 64, 2)))
        return out
    if key == "label_custom":
        if not isinstance(value, dict):
            raise HTTPException(422, "Etikettenmaße als Objekt angeben.")
        required = ("page_w", "page_h", "label_w", "label_h", "cols", "rows", "margin_left", "margin_top",
                    "gap_x", "gap_y")
        try:
            clean = {k: float(value[k]) for k in required}
        except (KeyError, TypeError, ValueError) as e:
            raise HTTPException(422, "Etikettenmaße unvollständig.") from e
        clean["cols"], clean["rows"] = int(clean["cols"]), int(clean["rows"])
        if clean["cols"] < 1 or clean["rows"] < 1 or clean["label_w"] <= 0 or clean["label_h"] <= 0:
            raise HTTPException(422, "Etikettenmaße ungültig.")
        return clean
    if key in _INT:
        lo, hi = _INT[key]
        try:
            v = int(value)
        except (TypeError, ValueError) as e:
            raise HTTPException(422, f"{key}: Ganzzahl erwartet.") from e
        if not lo <= v <= hi:
            raise HTTPException(422, f"{key}: Wert muss zwischen {lo} und {hi} liegen.")
        return v
    if key in _FLOAT:
        lo, hi = _FLOAT[key]
        try:
            v = float(value)
        except (TypeError, ValueError) as e:
            raise HTTPException(422, f"{key}: Zahl erwartet.") from e
        if not lo <= v <= hi:
            raise HTTPException(422, f"{key}: Wert muss zwischen {lo} und {hi} liegen.")
        return v
    if key in _BOOL:
        return bool(value)
    if key in _STR:
        v = str(value)
        if len(v) > _STR[key]:
            raise HTTPException(422, f"{key}: zu lang.")
        return v
    raise HTTPException(422, f"Unbekannte Einstellung: {key}")


def settings_out(db: Session) -> dict:
    values = st.get_many(db)
    values.pop("setup_complete", None)
    key = st.get_secret(db, "openrouter_api_key")
    values["openrouter_api_key_masked"] = security.mask_secret(key)
    values["openrouter_api_key_set"] = bool(key)
    values["label_templates"] = st.LABEL_TEMPLATES
    values["ai_prompt_default"] = st.DEFAULT_AI_PROMPT
    values["nfc_password_hex"] = security.nfc_password().hex().upper()
    return values


@router.get("/settings")
def get_settings(_: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    return settings_out(db)


class SettingsPatch(BaseModel):
    values: dict[str, Any] = {}
    openrouter_api_key: str | None = None  # "" clears the key


@router.patch("/settings")
def patch_settings(body: SettingsPatch, p: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    for key, value in body.values.items():
        if key in st.SECRET_KEYS or key == "setup_complete":
            raise HTTPException(422, f"{key} kann hier nicht gesetzt werden.")
        st.set_value(db, key, _validate_setting(key, value))
    if body.openrouter_api_key is not None:
        st.set_value(db, "openrouter_api_key", body.openrouter_api_key.strip())
    db.commit()
    return settings_out(db)


# --- users ----------------------------------------------------------------------


class UserIn(BaseModel):
    username: str
    display_name: str = ""
    # Empty: no password login, the account is used via Authentik only (link it with link-oidc).
    password: str = ""
    role: str = Field(default="member", pattern="^(admin|member)$")


class UserPatch(BaseModel):
    display_name: str | None = None
    role: str | None = Field(default=None, pattern="^(admin|member)$")
    disabled: bool | None = None
    password: str | None = None


def _last_active(db: Session) -> dict[str, object]:
    """Latest sign of life per user: device sync, web login or logged activity."""
    auth.flush_device_seen()
    db.commit()  # end the read snapshot so the flushed values are visible
    out: dict[str, object] = {}
    queries = (
        select(Device.user_id, func.max(Device.last_seen)).group_by(Device.user_id),
        select(AuthSession.user_id, func.max(AuthSession.last_seen)).group_by(AuthSession.user_id),
        select(ActivityLog.user_id, func.max(ActivityLog.created_at)).where(ActivityLog.user_id.is_not(None))
        .group_by(ActivityLog.user_id),
    )
    for stmt in queries:
        for user_id, value in db.execute(stmt):
            if isinstance(value, str):  # aggregates bypass the column type on SQLite
                value = datetime.fromisoformat(value).replace(tzinfo=UTC)
            elif value is not None and value.tzinfo is None:
                value = value.replace(tzinfo=UTC)
            if value is not None and (out.get(user_id) is None or value > out[user_id]):
                out[user_id] = value
    return out


@router.get("/users")
def list_users(_: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    last = _last_active(db)
    linked = set(db.scalars(select(OidcIdentity.user_id)))
    return [{**user_out(u), "last_active": ts(last.get(u.id)), "has_password": bool(u.password_hash),
             "oidc_linked": u.id in linked}
            for u in db.scalars(select(User).where(User.deleted_at.is_(None)).order_by(User.username))]


@router.post("/users")
def create_user(body: UserIn, _: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    username = validate_username(body.username)
    if body.password:
        validate_password(body.password)
    if db.scalar(select(User).where(User.username == username)):
        raise HTTPException(409, "Benutzername bereits vergeben.")
    u = User(username=username, display_name=body.display_name.strip() or username,
             password_hash=security.hash_password(body.password) if body.password else "", role=body.role)
    db.add(u)
    db.commit()
    return user_out(u)


def _admin_count(db: Session) -> int:
    return db.scalar(
        select(func.count()).select_from(User).where(
            User.role == "admin", User.disabled.is_(False), User.deleted_at.is_(None)
        )
    )


@router.patch("/users/{user_id}")
def update_user(user_id: str, body: UserPatch, p: auth.Principal = Depends(auth.admin),
                db: Session = Depends(get_db)):
    u = db.get(User, user_id)
    if u is None or u.deleted_at:
        raise HTTPException(404, "Benutzer nicht gefunden.")
    losing_admin = (body.role == "member" or body.disabled) and u.role == "admin" and not u.disabled
    if losing_admin and _admin_count(db) <= 1:
        raise HTTPException(409, "Es muss mindestens ein aktiver Administrator bleiben.")
    if body.display_name is not None:
        u.display_name = body.display_name.strip() or u.username
    if body.role is not None:
        u.role = body.role
    if body.disabled is not None:
        u.disabled = body.disabled
    if body.password:
        validate_password(body.password)
        u.password_hash = security.hash_password(body.password)
    if body.password or body.disabled:
        # Credential reset: end all web sessions and revoke all devices.
        for s in db.scalars(select(AuthSession).where(AuthSession.user_id == u.id)):
            db.delete(s)
        for d in db.scalars(select(Device).where(Device.user_id == u.id, Device.revoked_at.is_(None))):
            d.revoked_at = utcnow()
    db.commit()
    return user_out(u)


@router.delete("/users/{user_id}")
def delete_user(user_id: str, p: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    u = db.get(User, user_id)
    if u is None or u.deleted_at:
        raise HTTPException(404, "Benutzer nicht gefunden.")
    if u.id == p.user.id:
        raise HTTPException(409, "Du kannst dich nicht selbst löschen.")
    if u.role == "admin" and _admin_count(db) <= 1:
        raise HTTPException(409, "Es muss mindestens ein aktiver Administrator bleiben.")
    u.deleted_at = utcnow()
    u.disabled = True
    # Frees the Authentik account, so it can be linked to another user.
    unlink_identity(db, u.id)
    for s in db.scalars(select(AuthSession).where(AuthSession.user_id == u.id)):
        db.delete(s)
    for d in db.scalars(select(Device).where(Device.user_id == u.id, Device.revoked_at.is_(None))):
        d.revoked_at = utcnow()
    db.commit()
    return {"ok": True}


@router.delete("/users/{user_id}/oidc")
def unlink_user_oidc(user_id: str, _: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    """Remove the Authentik link (linking itself happens by login or with the CLI)."""
    u = db.get(User, user_id)
    if u is None or u.deleted_at:
        raise HTTPException(404, "Benutzer nicht gefunden.")
    unlink_identity(db, u.id)
    db.commit()
    return {"ok": True}


# --- devices --------------------------------------------------------------------


@router.get("/devices")
def list_devices(_: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    auth.flush_device_seen()
    db.commit()  # end the read snapshot so the flushed values are visible
    users = {u.id: u for u in db.scalars(select(User))}
    rows = db.scalars(select(Device).order_by(Device.revoked_at.is_not(None), Device.last_seen.desc())).all()
    return [
        {
            "id": d.id,
            "name": d.name,
            "user_id": d.user_id,
            "user": users[d.user_id].display_name if d.user_id in users else None,
            "created_at": ts(d.created_at),
            "last_seen": ts(d.last_seen),
            "revoked_at": ts(d.revoked_at),
        }
        for d in rows
    ]


@router.delete("/devices/{device_id}")
def revoke_device(device_id: str, _: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    d = db.get(Device, device_id)
    if d is None:
        raise HTTPException(404, "Gerät nicht gefunden.")
    d.revoked_at = d.revoked_at or utcnow()
    db.commit()
    return {"ok": True}


# --- logs -----------------------------------------------------------------------


@router.get("/activity")
def activity_log(
    limit: int = Query(default=100, le=500),
    before_id: int | None = None,
    _: auth.Principal = Depends(auth.admin),
    db: Session = Depends(get_db),
):
    stmt = select(ActivityLog).order_by(ActivityLog.id.desc()).limit(limit)
    if before_id:
        stmt = stmt.where(ActivityLog.id < before_id)
    names = {u.id: u.display_name for u in db.scalars(select(User))}
    return [
        {"id": r.id, "user": names.get(r.user_id), "action": r.action, "entity_type": r.entity_type,
         "entity_id": r.entity_id, "summary": r.summary, "created_at": ts(r.created_at)}
        for r in db.scalars(stmt)
    ]


@router.get("/conflicts")
def conflicts(limit: int = Query(default=100, le=500), _: auth.Principal = Depends(auth.admin),
              db: Session = Depends(get_db)):
    names = {u.id: u.display_name for u in db.scalars(select(User))}
    devices = {d.id: d.name for d in db.scalars(select(Device))}
    rows = db.scalars(select(SyncConflict).order_by(SyncConflict.id.desc()).limit(limit))
    return [
        {"id": c.id, "entity_type": c.entity_type, "entity_id": c.entity_id, "winner": c.winner,
         "lost_data": c.lost_data, "kept_data": c.kept_data, "user": names.get(c.user_id),
         "device": devices.get(c.device_id), "created_at": ts(c.created_at)}
        for c in rows
    ]


@router.get("/system")
def system(_: auth.Principal = Depends(auth.admin), db: Session = Depends(get_db)):
    count = lambda model: db.scalar(select(func.count()).select_from(model).where(model.deleted_at.is_(None)))  # noqa: E731
    db_size = sum(
        f.stat().st_size for f in (config.db_path(), config.db_path().with_name("inventa.db-wal")) if f.exists()
    )
    return {
        "version": config.VERSION,
        "counts": {"locations": count(Location), "items": count(Item), "photos": count(Photo),
                   "users": count(User)},
        "db_size_bytes": db_size,
    }
