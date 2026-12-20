"""Login via Authentik (OIDC): browser routes, the app's code exchange, own link.

Web:     /auth/oidc/login[?next=/path]       → provider → /auth/oidc/callback → session cookie
Link:    /auth/oidc/login?link=1 (signed in) → provider → callback stores the sub at the current account
Android: Custom Tab opens /auth/oidc/login?client=android&scheme=<app scheme>&challenge=<S256(verifier)>
         → provider → callback → <scheme>://oidc?code=<one-time code, 60 s>
         → POST /api/auth/oidc/exchange {code, verifier} → device token, as /api/auth/device

Without OIDC_ENABLED every route here answers 404 (and the SPA fallback never sees them).
"""

from __future__ import annotations

import logging
import re
from urllib.parse import urlencode

from fastapi import APIRouter, Depends, HTTPException, Request
from fastapi.responses import RedirectResponse
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import auth, config, oidc, security
from .. import settings_store as st
from ..db import get_db
from ..models import AuthSession, OidcIdentity, User
from ..serializers import user_out

log = logging.getLogger("inventa.oidc")

router = APIRouter(tags=["oidc"])

BINDER_COOKIE = "inventa_oidc"
# Custom URL schemes of the release and the debug app (applicationId). Nothing else gets a code.
ANDROID_SCHEMES = {"de.techkev.inventa", "de.techkev.inventa.debug"}
CHALLENGE_RE = re.compile(r"^[A-Za-z0-9_-]{43}$")


def enabled_config() -> oidc.Config:
    cfg = oidc.config()
    if not cfg.enabled:
        raise HTTPException(404, "Nicht gefunden.")
    return cfg


def public_base(request: Request, db: Session, cfg: oidc.Config) -> str:
    """APP_BASE_URL, else the base URL from the settings. Never guessed from the request
    behind the proxy, the redirect URI has to match the provider's setting exactly."""
    return cfg.app_base_url or st.public_base_url(db) or str(request.base_url).rstrip("/")


def safe_next(value: str | None) -> str:
    if value and value.startswith("/") and not value.startswith(("//", "/\\")):
        return value
    return "/"


def _secure(request: Request) -> bool:
    return request.url.scheme == "https"


def _web_redirect(path: str, **params: str) -> RedirectResponse:
    query = urlencode({k: v for k, v in params.items() if v})
    return RedirectResponse(f"{path}?{query}" if query else path, status_code=303)


def _app_redirect(scheme: str, **params: str) -> RedirectResponse:
    return RedirectResponse(f"{scheme}://oidc?{urlencode(params)}", status_code=303)


def _fail(p: oidc.PendingLogin | None, code: str) -> RedirectResponse:
    if p is not None and p.client == "android":
        return _app_redirect(p.app_scheme, error=code)
    if p is not None and p.link_user_id:
        return _web_redirect("/", oidc_error=code)
    return _web_redirect("/login", oidc_error=code, next=p.next if p and p.next != "/" else "")


@router.get("/auth/oidc/login", include_in_schema=False)
def oidc_login(
    request: Request,
    next: str = "/",
    link: int = 0,
    client: str = "web",
    scheme: str = "",
    challenge: str = "",
    db: Session = Depends(get_db),
):
    cfg = enabled_config()
    p = oidc.PendingLogin(nonce="", code_verifier="", binder_hash="", redirect_uri="", next=safe_next(next))
    if client == "android":
        if scheme not in ANDROID_SCHEMES or not CHALLENGE_RE.match(challenge):
            raise HTTPException(400, "Ungültige Anmeldeanfrage der App.")
        p.client, p.app_scheme, p.app_challenge, p.next = "android", scheme, challenge, "/"
    elif link:
        principal = auth.resolve(request, db)
        if principal is None or principal.device is not None:
            return _web_redirect("/login", next="/")
        p.link_user_id = principal.user.id

    p.redirect_uri = public_base(request, db, cfg) + oidc.CALLBACK_PATH
    p.nonce, p.code_verifier = oidc.random_token(), oidc.random_token()
    state = oidc.random_token()
    try:
        url = oidc.authorization_url(cfg, p.redirect_uri, state, p.nonce, p.code_verifier)
    except oidc.OidcError as e:
        log.warning("OIDC login not possible: %s", e)
        return _fail(p, e.code)

    # Ties the state to this browser, so a callback URL handed to someone else is useless.
    # Reused across tabs, so two parallel logins in one browser both work.
    binder = request.cookies.get(BINDER_COOKIE) or oidc.random_token()
    p.binder_hash = security.hash_token(binder)
    oidc.pending_logins.put(state, p)
    response = RedirectResponse(url, status_code=303)
    response.set_cookie(BINDER_COOKIE, binder, max_age=600, httponly=True, secure=_secure(request),
                        samesite="lax", path="/auth/oidc/")
    return response


@router.get("/auth/oidc/callback", include_in_schema=False)
def oidc_callback(
    request: Request,
    state: str = "",
    code: str = "",
    error: str = "",
    db: Session = Depends(get_db),
):
    cfg = enabled_config()
    p: oidc.PendingLogin | None = oidc.pending_logins.pop(state) if state else None
    binder = request.cookies.get(BINDER_COOKIE)
    if p is None or not binder or security.hash_token(binder) != p.binder_hash:
        return _fail(None, oidc.EXPIRED)
    if error or not code:
        log.info("OIDC provider returned error=%r", error)
        return _fail(p, oidc.DENIED)
    try:
        token = oidc.exchange_code(cfg, p.redirect_uri, code, p.code_verifier)
        claims = oidc.validate_id_token(cfg, token["id_token"], p.nonce)
        oidc.check_groups(cfg, claims)
    except oidc.OidcError as e:
        log.warning("OIDC login rejected (%s): %s", e.code, e)
        return _fail(p, e.code)

    sub = claims["sub"]
    identity = db.scalar(select(OidcIdentity).where(OidcIdentity.issuer == cfg.issuer, OidcIdentity.subject == sub))

    if p.link_user_id:
        if identity is not None and identity.user_id != p.link_user_id:
            return _fail(p, oidc.LINKED_ELSEWHERE)
        if identity is None:
            link_identity(db, p.link_user_id, cfg.issuer, sub)
            db.commit()
        response = _web_redirect("/", oidc=oidc.LINKED)
        response.delete_cookie(BINDER_COOKIE, path="/auth/oidc/")
        return response

    if identity is None:
        # Logged so the admin can link it: inventa link-oidc <user> <sub>
        log.warning("OIDC login with unlinked sub=%s (preferred_username=%r)", sub, claims.get("preferred_username"))
        return _fail(p, oidc.UNKNOWN_USER)
    user = db.get(User, identity.user_id)
    if user is None or user.disabled or user.deleted_at is not None:
        return _fail(p, oidc.DISABLED)

    if p.client == "android":
        app_code = oidc.random_token()
        oidc.app_codes.put(app_code, oidc.AppCode(user_id=user.id, challenge=p.app_challenge))
        response = _app_redirect(p.app_scheme, code=app_code)
    else:
        response = RedirectResponse(p.next, status_code=303)
        # Fresh session id; whatever session this browser had before is dropped.
        auth.destroy_session(db, request, response)
        auth.create_session(db, request, response, user, oidc_id_token=token["id_token"] if cfg.rp_logout else None)
        db.commit()
    response.delete_cookie(BINDER_COOKIE, path="/auth/oidc/")
    return response


class ExchangeIn(BaseModel):
    code: str = Field(max_length=128)
    verifier: str = Field(max_length=128)
    device_name: str = Field(default="Android", max_length=128)


@router.post("/api/auth/oidc/exchange")
def oidc_exchange(body: ExchangeIn, db: Session = Depends(get_db)):
    """App: one-time code from the callback + its verifier → device token."""
    enabled_config()
    entry: oidc.AppCode | None = oidc.app_codes.pop(body.code)
    if entry is None or oidc.s256(body.verifier) != entry.challenge:
        raise HTTPException(401, "Der Anmeldecode ist ungültig oder abgelaufen. Bitte erneut anmelden.")
    user = db.get(User, entry.user_id)
    if user is None or user.disabled or user.deleted_at is not None:
        raise HTTPException(401, "Dieses Konto ist deaktiviert.")
    device, token = auth.create_device(db, user, body.device_name)
    db.commit()
    return {"token": token, "device_id": device.id, "user": user_out(user), "server_version": config.VERSION}


@router.delete("/api/auth/oidc/link")
def unlink_own(principal: auth.Principal = Depends(auth.current), db: Session = Depends(get_db)):
    cfg = enabled_config()
    user = db.get(User, principal.user.id)
    if not user.password_hash:
        raise HTTPException(409, "Ohne Passwort könntest du dich danach nicht mehr anmelden.")
    unlink_identity(db, user.id, cfg.issuer)
    db.commit()
    return {"ok": True}


# --- shared with the CLI and the admin API ---------------------------------------------


def link_identity(db: Session, user_id: str, issuer: str, subject: str) -> None:
    """Link (or re-link) the account at `issuer` of a user. Raises ValueError if the
    subject already belongs to another user."""
    other = db.scalar(select(OidcIdentity).where(OidcIdentity.issuer == issuer, OidcIdentity.subject == subject))
    if other is not None and other.user_id != user_id:
        raise ValueError("subject linked to another user")
    if other is not None:
        return
    unlink_identity(db, user_id, issuer)
    db.flush()
    db.add(OidcIdentity(user_id=user_id, issuer=issuer, subject=subject))


def unlink_identity(db: Session, user_id: str, issuer: str | None = None) -> int:
    stmt = select(OidcIdentity).where(OidcIdentity.user_id == user_id)
    if issuer is not None:
        stmt = stmt.where(OidcIdentity.issuer == issuer)
    rows = list(db.scalars(stmt))
    for row in rows:
        db.delete(row)
    return len(rows)


def is_linked(db: Session, user_id: str) -> bool:
    return db.scalar(select(OidcIdentity.id).where(OidcIdentity.user_id == user_id).limit(1)) is not None


def rp_logout_url(request: Request, db: Session) -> str | None:
    """Provider logout for the current session, if OIDC_RP_LOGOUT is on and it was an OIDC login."""
    cfg = oidc.config()
    token = request.cookies.get(auth.SESSION_COOKIE)
    if not (cfg.rp_logout and token):
        return None
    sess = db.get(AuthSession, security.hash_token(token))
    if sess is None or not sess.oidc_id_token:
        return None
    return oidc.logout_url(cfg, sess.oidc_id_token, public_base(request, db, cfg) + "/login")
