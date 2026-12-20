"""Login via an OpenID Connect provider (Authentik).

The server is the only OIDC client: confidential, authorization code flow with
PKCE (S256), state and nonce. Neither the browser nor the app ever sees the
provider's tokens. A successful callback creates the same AuthSession as a
password login, or, for the app, a one-time code that the app exchanges for its
normal device token (see routers/oidc_routes.py).

Accounts are matched by (issuer, sub) only. Nothing is created and no local
data (name, role) is taken from the token.

Configuration comes from the environment (unlike the functional settings in
the database), so a broken provider setup can always be undone without the UI.
Discovery and JWKS are loaded on first use and cached; if the provider is down,
the app still starts and the password login keeps working.
"""

from __future__ import annotations

import base64
import hashlib
import logging
import os
import secrets
import threading
import time
import warnings
from dataclasses import dataclass, field
from pathlib import Path

import httpx
from authlib.oidc.core import CodeIDToken
from joserfc import jwt
from joserfc.errors import InvalidKeyIdError, JoseError
from joserfc.jwk import KeySet
from joserfc.jws import JWSRegistry

with warnings.catch_warnings():
    # Authlib 1.9 prefers the separate httpx2 package and warns when it falls back to httpx.
    warnings.simplefilter("ignore", DeprecationWarning)
    from authlib.integrations.httpx_client import OAuth2Client

log = logging.getLogger("inventa.oidc")

CALLBACK_PATH = "/auth/oidc/callback"
LOGIN_PATH = "/auth/oidc/login"
LEEWAY_S = 60
ALGORITHMS = ["RS256", "ES256"]
METADATA_TTL_S = 3600
HTTP_TIMEOUT_S = 5.0


# --- configuration ---------------------------------------------------------------


def _flag(name: str) -> bool:
    return os.environ.get(name, "").strip().lower() in {"1", "true", "yes", "on"}


def _client_secret() -> str:
    path = os.environ.get("OIDC_CLIENT_SECRET_FILE", "").strip()
    if path:
        try:
            return Path(path).read_text().strip()
        except OSError:
            log.error("OIDC_CLIENT_SECRET_FILE %s cannot be read", path)
            return ""
    return os.environ.get("OIDC_CLIENT_SECRET", "").strip()


@dataclass(frozen=True)
class Config:
    enabled: bool
    issuer: str
    client_id: str
    client_secret: str
    scopes: str
    button_label: str
    allowed_groups: frozenset[str]
    only: bool
    rp_logout: bool
    app_base_url: str


def config() -> Config:
    """Read on every call; cheap, and tests can change the environment."""
    issuer = os.environ.get("OIDC_ISSUER", "").strip()
    client_id = os.environ.get("OIDC_CLIENT_ID", "").strip()
    enabled = _flag("OIDC_ENABLED")
    if enabled and not (issuer and client_id):
        log.error("OIDC_ENABLED is set, but OIDC_ISSUER or OIDC_CLIENT_ID is missing; OIDC login stays off")
        enabled = False
    groups = os.environ.get("OIDC_ALLOWED_GROUPS", "")
    return Config(
        enabled=enabled,
        issuer=issuer,
        client_id=client_id,
        client_secret=_client_secret(),
        scopes=os.environ.get("OIDC_SCOPES", "").strip() or "openid profile email",
        button_label=os.environ.get("OIDC_BUTTON_LABEL", "").strip() or "Mit Authentik anmelden",
        allowed_groups=frozenset(g.strip() for g in groups.split(",") if g.strip()),
        only=enabled and _flag("OIDC_ONLY"),
        rp_logout=enabled and _flag("OIDC_RP_LOGOUT"),
        app_base_url=os.environ.get("APP_BASE_URL", "").strip().rstrip("/"),
    )


# --- errors ------------------------------------------------------------------------

# Error codes travel in redirects (?oidc_error=...) to the web UI and the app, which
# turn them into text. No free text in URLs, so nobody can put words on our login page.
UNAVAILABLE = "unavailable"  # provider not reachable or misconfigured
FAILED = "failed"  # token exchange or ID token check failed
EXPIRED = "expired"  # unknown/expired state, or the browser lost the binding cookie
DENIED = "denied"  # provider returned an error (e.g. user cancelled)
UNKNOWN_USER = "unknown_user"  # no account linked to this sub
DISABLED = "disabled"  # linked account is disabled or deleted
GROUP = "group"  # not in OIDC_ALLOWED_GROUPS
LINKED_ELSEWHERE = "linked_elsewhere"  # self-link: sub belongs to another account
LINKED = "linked"  # self-link succeeded (not an error, same channel)


class OidcError(Exception):
    def __init__(self, code: str, detail: str = ""):
        super().__init__(detail or code)
        self.code = code


# --- provider (discovery, JWKS, token endpoint) --------------------------------------


class Provider:
    """Lazily loaded, cached provider metadata and keys. One instance per process."""

    def __init__(self):
        self._lock = threading.Lock()
        self._issuer = ""
        self._metadata: dict | None = None
        self._metadata_at = 0.0
        self._jwks: dict | None = None
        # Tests inject an httpx.MockTransport here.
        self.transport: httpx.BaseTransport | None = None

    def reset(self) -> None:
        with self._lock:
            self._issuer, self._metadata, self._metadata_at, self._jwks = "", None, 0.0, None

    def _get_json(self, url: str) -> dict:
        last: Exception | None = None
        for attempt in range(2):
            try:
                with httpx.Client(timeout=HTTP_TIMEOUT_S, transport=self.transport) as c:
                    r = c.get(url)
                    r.raise_for_status()
                    data = r.json()
                if not isinstance(data, dict):
                    raise ValueError("no JSON object")
                return data
            except (httpx.HTTPError, ValueError) as e:
                last = e
                if attempt == 0:
                    time.sleep(0.3)
        raise OidcError(UNAVAILABLE, f"{url}: {last}")

    def metadata(self, cfg: Config) -> dict:
        with self._lock:
            fresh = time.monotonic() - self._metadata_at < METADATA_TTL_S
            if self._metadata is not None and self._issuer == cfg.issuer and fresh:
                return self._metadata
        url = cfg.issuer.rstrip("/") + "/.well-known/openid-configuration"
        data = self._get_json(url)
        # OIDC Discovery 4.3: the issuer in the document must be exactly the configured one.
        if data.get("issuer") != cfg.issuer:
            log.error("OIDC issuer mismatch: configured %r, discovery says %r", cfg.issuer, data.get("issuer"))
            raise OidcError(UNAVAILABLE, "issuer mismatch")
        for key in ("authorization_endpoint", "token_endpoint", "jwks_uri"):
            if not data.get(key):
                raise OidcError(UNAVAILABLE, f"discovery without {key}")
        with self._lock:
            if self._issuer != cfg.issuer:
                self._jwks = None
            self._issuer, self._metadata, self._metadata_at = cfg.issuer, data, time.monotonic()
        return data

    def jwks(self, cfg: Config, force: bool = False) -> KeySet:
        meta = self.metadata(cfg)
        with self._lock:
            cached = self._jwks
        if cached is None or force:
            cached = self._get_json(meta["jwks_uri"])
            with self._lock:
                self._jwks = cached
        try:
            return KeySet.import_key_set(cached)
        except (JoseError, ValueError, KeyError, TypeError) as e:
            raise OidcError(UNAVAILABLE, f"bad JWKS: {e}") from e

    def client(self, cfg: Config, redirect_uri: str) -> OAuth2Client:
        return OAuth2Client(
            client_id=cfg.client_id,
            client_secret=cfg.client_secret or None,
            scope=cfg.scopes,
            redirect_uri=redirect_uri,
            code_challenge_method="S256",
            timeout=HTTP_TIMEOUT_S,
            transport=self.transport,
        )


provider = Provider()


def authorization_url(cfg: Config, redirect_uri: str, state: str, nonce: str, code_verifier: str) -> str:
    meta = provider.metadata(cfg)
    with provider.client(cfg, redirect_uri) as client:
        url, _ = client.create_authorization_url(
            meta["authorization_endpoint"], state=state, nonce=nonce, code_verifier=code_verifier
        )
    return url


def exchange_code(cfg: Config, redirect_uri: str, code: str, code_verifier: str) -> dict:
    """Token request at the provider. Returns the token response (with id_token)."""
    meta = provider.metadata(cfg)
    try:
        with provider.client(cfg, redirect_uri) as client:
            token = client.fetch_token(meta["token_endpoint"], code=code, code_verifier=code_verifier)
    except httpx.TransportError as e:
        raise OidcError(UNAVAILABLE, f"token endpoint: {e}") from e
    except Exception as e:  # OAuthError, HTTP errors, invalid JSON
        raise OidcError(FAILED, f"token endpoint: {e}") from e
    if not token.get("id_token"):
        raise OidcError(FAILED, "token response without id_token")
    return dict(token)


def validate_id_token(cfg: Config, id_token: str, nonce: str) -> dict:
    """Signature (JWKS), iss, aud, exp/iat with leeway and nonce. Returns the claims."""
    registry = JWSRegistry(algorithms=ALGORITHMS, strict_check_header=False)
    try:
        try:
            decoded = jwt.decode(id_token, provider.jwks(cfg), registry=registry)
        except InvalidKeyIdError:
            # Key rotation at the provider: load the key set once more.
            decoded = jwt.decode(id_token, provider.jwks(cfg, force=True), registry=registry)
        claims = CodeIDToken(
            decoded.claims,
            decoded.header,
            {
                "iss": {"essential": True, "value": cfg.issuer},
                "aud": {"essential": True, "value": cfg.client_id},
                "sub": {"essential": True},
            },
            {"nonce": nonce, "client_id": cfg.client_id},
        )
        claims.validate(leeway=LEEWAY_S)
    except OidcError:
        raise
    except (JoseError, ValueError) as e:
        raise OidcError(FAILED, f"ID token rejected: {e}") from e
    if not nonce or claims.get("nonce") != nonce:
        raise OidcError(FAILED, "ID token without matching nonce")
    if not isinstance(claims.get("sub"), str) or not claims["sub"]:
        raise OidcError(FAILED, "ID token without sub")
    return dict(claims)


def check_groups(cfg: Config, claims: dict) -> None:
    if not cfg.allowed_groups:
        return
    groups = claims.get("groups") or []
    if isinstance(groups, str):
        groups = [groups]
    if not cfg.allowed_groups.intersection(groups):
        raise OidcError(GROUP, f"sub {claims.get('sub')} not in {sorted(cfg.allowed_groups)}")


def logout_url(cfg: Config, id_token: str, post_logout_redirect_uri: str) -> str | None:
    """RP-initiated logout at the provider, or None if not available."""
    try:
        meta = provider.metadata(cfg)
    except OidcError:
        return None
    endpoint = meta.get("end_session_endpoint")
    if not endpoint:
        return None
    from authlib.common.urls import add_params_to_uri

    return add_params_to_uri(endpoint, {"id_token_hint": id_token, "post_logout_redirect_uri": post_logout_redirect_uri})


# --- short-lived state (single process, like the login rate limiter) -----------------


def s256(verifier: str) -> str:
    return base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()


def random_token() -> str:
    return secrets.token_urlsafe(32)


@dataclass
class PendingLogin:
    """Between /auth/oidc/login and the callback; keyed by `state`."""

    nonce: str
    code_verifier: str
    binder_hash: str  # hash of the cookie that ties the flow to the browser that started it
    redirect_uri: str
    client: str = "web"  # "web" or "android"
    next: str = "/"
    link_user_id: str | None = None
    app_scheme: str = ""
    app_challenge: str = ""


@dataclass
class AppCode:
    """One-time code for the app, keyed by the code; bound to the app's PKCE-style challenge."""

    user_id: str
    challenge: str


@dataclass
class TtlStore:
    ttl_s: int
    _items: dict = field(default_factory=dict)
    _lock: threading.Lock = field(default_factory=threading.Lock)

    def put(self, key: str, value) -> None:
        now = time.monotonic()
        with self._lock:
            for k in [k for k, (at, _) in self._items.items() if now - at > self.ttl_s]:
                del self._items[k]
            self._items[key] = (now, value)

    def pop(self, key: str):
        with self._lock:
            entry = self._items.pop(key, None)
        if entry is None or time.monotonic() - entry[0] > self.ttl_s:
            return None
        return entry[1]

    def clear(self) -> None:
        with self._lock:
            self._items.clear()


pending_logins = TtlStore(ttl_s=600)
app_codes = TtlStore(ttl_s=60)
