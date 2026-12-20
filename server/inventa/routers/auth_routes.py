"""Setup wizard, login/logout, device login, own profile."""

from __future__ import annotations

import re

from fastapi import APIRouter, Depends, HTTPException, Request, Response
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import auth, config, oidc, security
from .. import settings_store as st
from ..db import get_db
from ..models import AuthSession, User
from ..serializers import user_out

router = APIRouter(prefix="/api", tags=["auth"])

USERNAME_RE = re.compile(r"^[a-z0-9._-]{2,64}$")
MIN_PASSWORD = 8


def validate_username(username: str) -> str:
    username = username.strip().lower()
    if not USERNAME_RE.match(username):
        raise HTTPException(422, "Benutzername: 2–64 Zeichen, nur a–z, 0–9, Punkt, Minus, Unterstrich.")
    return username


def validate_password(password: str) -> None:
    if len(password) < MIN_PASSWORD:
        raise HTTPException(422, f"Das Passwort muss mindestens {MIN_PASSWORD} Zeichen lang sein.")


def normalize_base_url(url: str) -> str:
    url = url.strip().rstrip("/")
    if url and not re.match(r"^https?://[^\s/]+(:\d+)?(/[^\s]*)?$", url):
        raise HTTPException(422, "Die Basis-URL muss mit http:// oder https:// beginnen.")
    return url


class SetupIn(BaseModel):
    username: str
    display_name: str = ""
    password: str
    base_url: str
    openrouter_api_key: str | None = None


@router.get("/setup/status")
def setup_status(request: Request, db: Session = Depends(get_db)):
    return {
        "setup_complete": bool(st.get(db, "setup_complete")),
        "suggested_base_url": str(request.base_url).rstrip("/"),
        "version": config.VERSION,
        "oidc": oidc_options(),
    }


def oidc_options() -> dict:
    """What the login screens (web and app) need to know; nothing when OIDC is off."""
    cfg = oidc.config()
    if not cfg.enabled:
        return {"enabled": False}
    return {"enabled": True, "button_label": cfg.button_label, "only": cfg.only}


def check_password_login_allowed(user: User) -> None:
    """OIDC_ONLY: the password login stays open for admins only (emergency access)."""
    if oidc.config().only and user.role != "admin":
        raise HTTPException(403, "Die Anmeldung mit Passwort ist abgeschaltet. Bitte über Authentik anmelden.")


@router.post("/setup")
def setup(body: SetupIn, request: Request, response: Response, db: Session = Depends(get_db)):
    if st.get(db, "setup_complete"):
        raise HTTPException(409, "Die Einrichtung ist bereits abgeschlossen.")
    username = validate_username(body.username)
    validate_password(body.password)
    base_url = normalize_base_url(body.base_url)
    if not base_url:
        raise HTTPException(422, "Bitte eine Basis-URL angeben.")
    user = User(
        username=username,
        display_name=body.display_name.strip() or username,
        password_hash=security.hash_password(body.password),
        role="admin",
    )
    db.add(user)
    db.flush()
    st.set_value(db, "base_url", base_url)
    if body.openrouter_api_key and body.openrouter_api_key.strip():
        st.set_value(db, "openrouter_api_key", body.openrouter_api_key.strip())
    st.set_value(db, "setup_complete", True)
    auth.create_session(db, request, response, user)
    db.commit()
    return {"user": user_out(user)}


class LoginIn(BaseModel):
    username: str
    password: str


@router.post("/auth/login")
def login(body: LoginIn, request: Request, response: Response, db: Session = Depends(get_db)):
    auth.check_login_allowed(request, body.username)
    user = auth.authenticate(db, body.username, body.password)
    if user is None:
        auth.record_login_failure(request, body.username)
        raise HTTPException(401, "Benutzername oder Passwort falsch.")
    check_password_login_allowed(user)
    auth.create_session(db, request, response, user)
    db.commit()
    return {"user": user_out(user)}


@router.post("/auth/logout")
def logout(request: Request, response: Response, db: Session = Depends(get_db)):
    from .oidc_routes import rp_logout_url

    # Only with OIDC_RP_LOGOUT; by default only this app signs out, other apps stay signed in.
    logout_url = rp_logout_url(request, db)
    auth.destroy_session(db, request, response)
    db.commit()
    return {"ok": True, "logout_url": logout_url}


class DeviceLoginIn(BaseModel):
    username: str
    password: str
    device_name: str = Field(default="Android", max_length=128)


@router.post("/auth/device")
def device_login(body: DeviceLoginIn, request: Request, db: Session = Depends(get_db)):
    """App login: returns a long-lived device token (shown exactly once)."""
    auth.check_login_allowed(request, body.username)
    user = auth.authenticate(db, body.username, body.password)
    if user is None:
        auth.record_login_failure(request, body.username)
        raise HTTPException(401, "Benutzername oder Passwort falsch.")
    check_password_login_allowed(user)
    device, token = auth.create_device(db, user, body.device_name)
    db.commit()
    return {"token": token, "device_id": device.id, "user": user_out(user), "server_version": config.VERSION}


@router.post("/auth/device/logout")
def device_logout(principal: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    if principal.device is None:
        raise HTTPException(400, "Kein Geräte-Token.")
    from ..models import utcnow

    device = db.merge(principal.device)
    device.revoked_at = utcnow()
    db.commit()
    return {"ok": True}


@router.get("/auth/me")
def me(principal: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    from .oidc_routes import is_linked

    return {
        "user": user_out(principal.user),
        "has_password": bool(principal.user.password_hash),
        "oidc_linked": is_linked(db, principal.user.id),
        "device_id": principal.device.id if principal.device else None,
        "base_url": st.public_base_url(db),
        "nfc_write_protect": bool(st.get(db, "nfc_write_protect")),
        # Server-wide NTAG password; the app keeps it, so it can protect tags offline.
        "nfc_password_hex": security.nfc_password().hex().upper(),
        "nfc_pack_hex": security.NFC_PACK.hex().upper(),
        "max_upload_mb": int(st.get(db, "max_upload_mb") or 25),
    }


class PasswordIn(BaseModel):
    current_password: str
    new_password: str


@router.post("/auth/password")
def change_password(
    body: PasswordIn,
    request: Request,
    principal: auth.Principal = Depends(auth.current),
    db: Session = Depends(get_db),
):
    user = db.get(User, principal.user.id)
    if not security.verify_password(user.password_hash, body.current_password):
        raise HTTPException(403, "Das aktuelle Passwort ist falsch.")
    validate_password(body.new_password)
    user.password_hash = security.hash_password(body.new_password)
    # Log out other browser sessions, keep the current one.
    current = request.cookies.get(auth.SESSION_COOKIE)
    keep = security.hash_token(current) if current else None
    for s in db.scalars(select(AuthSession).where(AuthSession.user_id == user.id)):
        if s.token_hash != keep:
            db.delete(s)
    db.commit()
    return {"ok": True}
