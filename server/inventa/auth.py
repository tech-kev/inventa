"""Authentication.

Two credential types resolve to the same Principal: the web session cookie
and the app's device bearer token. Both are opaque random tokens stored only
as hashes. A future OIDC login only needs to create an AuthSession after the
callback (see routers/oidc_routes.py); nothing else depends on how the user
proved their identity.
"""

from __future__ import annotations

import threading
import time
from collections import defaultdict, deque
from dataclasses import dataclass
from datetime import timedelta

from fastapi import Depends, HTTPException, Request, Response, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from . import security
from .db import WriteSession, get_db
from .models import AuthSession, Device, User, utcnow

SESSION_COOKIE = "inventa_session"
SESSION_DAYS = 30
CSRF_HEADER = "x-inventa-csrf"
UNSAFE_METHODS = {"POST", "PUT", "PATCH", "DELETE"}


@dataclass
class Principal:
    user: User
    device: Device | None = None

    @property
    def is_admin(self) -> bool:
        return self.user.role == "admin"


# --- login rate limit -------------------------------------------------------


class RateLimiter:
    """Sliding window per key, in memory (single process)."""

    def __init__(self, max_attempts: int, window_s: int):
        self.max_attempts = max_attempts
        self.window_s = window_s
        self._hits: dict[str, deque] = defaultdict(deque)
        self._lock = threading.Lock()
        self._next_sweep = 0.0

    def _prune(self, key: str, now: float) -> deque:
        q = self._hits[key]
        while q and q[0] < now - self.window_s:
            q.popleft()
        return q

    def _sweep(self, now: float) -> None:
        """Drop keys without hits in the window, so the dict cannot grow without bound
        (every IP and every tried username is a key). Runs at most once per window."""
        if now < self._next_sweep:
            return
        self._next_sweep = now + self.window_s
        cutoff = now - self.window_s
        for key in [k for k, q in self._hits.items() if not q or q[-1] < cutoff]:
            del self._hits[key]

    def blocked(self, key: str) -> int:
        """Seconds until the next attempt is allowed, 0 if allowed now."""
        now = time.monotonic()
        with self._lock:
            self._sweep(now)
            if key not in self._hits:
                return 0
            q = self._prune(key, now)
            if not q:
                del self._hits[key]
                return 0
            if len(q) < self.max_attempts:
                return 0
            return int(q[0] + self.window_s - now) + 1

    def hit(self, key: str) -> None:
        now = time.monotonic()
        with self._lock:
            self._sweep(now)
            self._hits[key].append(now)

    def reset(self, key: str) -> None:
        with self._lock:
            self._hits.pop(key, None)


login_limiter = RateLimiter(max_attempts=10, window_s=15 * 60)


def client_ip(request: Request) -> str:
    # uvicorn applies X-Forwarded-For via --proxy-headers; Cloudflare sets this one too.
    cf = request.headers.get("cf-connecting-ip")
    if cf:
        return cf
    return request.client.host if request.client else "unknown"


def check_login_allowed(request: Request, username: str) -> None:
    for key in (f"ip:{client_ip(request)}", f"user:{username.lower()}"):
        wait = login_limiter.blocked(key)
        if wait:
            raise HTTPException(
                status.HTTP_429_TOO_MANY_REQUESTS,
                f"Zu viele Anmeldeversuche. Bitte in {max(1, wait // 60)} Minuten erneut versuchen.",
                headers={"Retry-After": str(wait)},
            )


def record_login_failure(request: Request, username: str) -> None:
    login_limiter.hit(f"ip:{client_ip(request)}")
    login_limiter.hit(f"user:{username.lower()}")


def authenticate(db: Session, username: str, password: str) -> User | None:
    user = db.scalar(select(User).where(User.username == username.strip().lower(), User.deleted_at.is_(None)))
    if user is None or user.disabled:
        # Same cost as a real check to avoid user enumeration by timing.
        security.verify_password(_DUMMY_HASH, password)
        return None
    if not security.verify_password(user.password_hash, password):
        return None
    return user


_DUMMY_HASH = security.hash_password("timing-equaliser")


# --- sessions ------------------------------------------------------------------


def create_session(db: Session, request: Request, response: Response, user: User,
                   oidc_id_token: str | None = None) -> None:
    token = security.base62_token(256)
    db.add(
        AuthSession(
            token_hash=security.hash_token(token),
            user_id=user.id,
            expires_at=utcnow() + timedelta(days=SESSION_DAYS),
            user_agent=(request.headers.get("user-agent") or "")[:255],
            oidc_id_token=oidc_id_token,
        )
    )
    response.set_cookie(
        SESSION_COOKIE,
        token,
        max_age=SESSION_DAYS * 86400,
        httponly=True,
        secure=request.url.scheme == "https",
        samesite="lax",
        path="/",
    )


def destroy_session(db: Session, request: Request, response: Response) -> None:
    token = request.cookies.get(SESSION_COOKIE)
    if token:
        row = db.get(AuthSession, security.hash_token(token))
        if row:
            db.delete(row)
    response.delete_cookie(SESSION_COOKIE, path="/")


def create_device(db: Session, user: User, name: str) -> tuple[Device, str]:
    token = "inv_" + security.base62_token(256)
    device = Device(user_id=user.id, name=name[:128] or "Android", token_hash=security.hash_token(token))
    db.add(device)
    return device, token


# last_seen is buffered in memory and written by the background scheduler, so
# authenticating never needs a second write transaction inside a request.
_device_seen: dict[str, object] = {}
_device_seen_lock = threading.Lock()


def _touch_device(device_id: str) -> None:
    with _device_seen_lock:
        _device_seen[device_id] = utcnow()


def flush_device_seen() -> None:
    with _device_seen_lock:
        pending = dict(_device_seen)
        _device_seen.clear()
    if not pending:
        return
    with WriteSession() as s:
        for device_id, seen in pending.items():
            d = s.get(Device, device_id)
            if d:
                d.last_seen = seen
        s.commit()


def resolve(request: Request, db: Session) -> Principal | None:
    auth = request.headers.get("authorization", "")
    if auth.lower().startswith("bearer "):
        token = auth[7:].strip()
        device = db.scalar(select(Device).where(Device.token_hash == security.hash_token(token)))
        if device is None or device.revoked_at is not None:
            return None
        user = db.get(User, device.user_id)
        if user is None or user.disabled or user.deleted_at is not None:
            return None
        _touch_device(device.id)
        return Principal(user=user, device=device)

    token = request.cookies.get(SESSION_COOKIE)
    if not token:
        return None
    sess = db.get(AuthSession, security.hash_token(token))
    if sess is None or sess.expires_at < utcnow():
        return None
    user = db.get(User, sess.user_id)
    if user is None or user.disabled or user.deleted_at is not None:
        return None
    if request.method in UNSAFE_METHODS and request.headers.get(CSRF_HEADER) != "1":
        # Custom header forces a CORS preflight, so cross-site forms cannot send it.
        raise HTTPException(status.HTTP_403_FORBIDDEN, "CSRF-Header fehlt.")
    return Principal(user=user)


def current(request: Request, db: Session = Depends(get_db)) -> Principal:
    principal = resolve(request, db)
    if principal is None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Nicht angemeldet.")
    request.state.principal = principal
    return principal


def optional(request: Request, db: Session = Depends(get_db)) -> Principal | None:
    return resolve(request, db)


def admin(principal: Principal = Depends(current)) -> Principal:
    if not principal.is_admin:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Nur für Administratoren.")
    return principal
