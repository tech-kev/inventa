"""Login via OIDC against a mocked provider (discovery, JWKS and token endpoint via httpx.MockTransport)."""

import base64
import time
from urllib.parse import parse_qs, urlparse

import httpx
import pytest
from fastapi.testclient import TestClient
from joserfc import jwt
from joserfc.jwk import RSAKey

from inventa import oidc
from tests.conftest import ADMIN

ISSUER = "https://auth.example.org/application/o/inventa/"
CLIENT_ID = "inventa-client"
CLIENT_SECRET = "s3cret"
SUB = "a" * 64


class FakeIdp:
    def __init__(self):
        self.key = RSAKey.generate_key(2048, parameters={"kid": "k1"})
        self.codes: dict[str, dict] = {}
        self.sub = SUB
        self.claims: dict = {}  # overrides for the next ID token
        self.sign_key = self.key
        self.down = False
        self.jwks_fetches = 0

    def metadata(self):
        return {
            "issuer": ISSUER,
            "authorization_endpoint": "https://auth.example.org/application/o/authorize/",
            "token_endpoint": "https://auth.example.org/application/o/token/",
            "jwks_uri": ISSUER + "jwks/",
            "end_session_endpoint": ISSUER + "end-session/",
            "id_token_signing_alg_values_supported": ["RS256"],
        }

    def handler(self, request: httpx.Request) -> httpx.Response:
        if self.down:
            raise httpx.ConnectError("down", request=request)
        url = str(request.url)
        if url == ISSUER + ".well-known/openid-configuration":
            return httpx.Response(200, json=self.metadata())
        if url == ISSUER + "jwks/":
            self.jwks_fetches += 1
            return httpx.Response(200, json={"keys": [self.key.as_dict(private=False)]})
        if url == self.metadata()["token_endpoint"]:
            return self.token(request)
        return httpx.Response(404)

    def token(self, request: httpx.Request) -> httpx.Response:
        expected = "Basic " + base64.b64encode(f"{CLIENT_ID}:{CLIENT_SECRET}".encode()).decode()
        if request.headers.get("authorization") != expected:
            return httpx.Response(401, json={"error": "invalid_client"})
        form = parse_qs(request.content.decode())
        grant = self.codes.pop(form["code"][0], None)
        if grant is None or oidc.s256(form["code_verifier"][0]) != grant["code_challenge"]:
            return httpx.Response(400, json={"error": "invalid_grant"})
        now = int(time.time())
        claims = {"iss": ISSUER, "sub": self.sub, "aud": CLIENT_ID, "iat": now, "exp": now + 300,
                  "nonce": grant["nonce"], "email": "inventa@kevin-theil.de", "name": "Von Authentik",
                  "groups": ["Familie"], **self.claims}
        id_token = jwt.encode({"alg": "RS256", "kid": self.sign_key.kid}, claims, self.sign_key)
        return httpx.Response(200, json={"access_token": "at", "token_type": "Bearer", "expires_in": 300,
                                         "id_token": id_token})

    def authorize(self, location: str) -> tuple[str, str]:
        """What the provider does after the user signed in: returns (state, code)."""
        q = {k: v[0] for k, v in parse_qs(urlparse(location).query).items()}
        assert location.startswith(self.metadata()["authorization_endpoint"])
        assert q["response_type"] == "code" and q["client_id"] == CLIENT_ID
        assert q["code_challenge_method"] == "S256" and q["nonce"] and q["state"]
        assert q["redirect_uri"] == "https://inventa.example.org/auth/oidc/callback"
        code = oidc.random_token()
        self.codes[code] = q
        return q["state"], code


@pytest.fixture()
def idp(monkeypatch):
    fake = FakeIdp()
    for k, v in {"OIDC_ENABLED": "true", "OIDC_ISSUER": ISSUER, "OIDC_CLIENT_ID": CLIENT_ID,
                 "OIDC_CLIENT_SECRET": CLIENT_SECRET}.items():
        monkeypatch.setenv(k, v)
    oidc.provider.reset()
    oidc.pending_logins.clear()
    oidc.app_codes.clear()
    oidc.provider.transport = httpx.MockTransport(fake.handler)
    yield fake
    oidc.provider.transport = None
    oidc.provider.reset()


def new_client(app) -> TestClient:
    return TestClient(app, headers={"x-inventa-csrf": "1"}, follow_redirects=False)


def start(c: TestClient, idp: FakeIdp, **params) -> tuple[str, str]:
    r = c.get("/auth/oidc/login", params=params)
    assert r.status_code == 303, r.text
    return idp.authorize(r.headers["location"])


def oidc_login(c: TestClient, idp: FakeIdp, **params) -> httpx.Response:
    state, code = start(c, idp, **params)
    return c.get("/auth/oidc/callback", params={"state": state, "code": code})


def error_of(r: httpx.Response) -> str | None:
    return parse_qs(urlparse(r.headers["location"]).query).get("oidc_error", [None])[0]


def link(*args: str) -> None:
    from inventa.cli import main

    main(["link-oidc", *args])


# --- login ---------------------------------------------------------------------------


def test_linked_sub_logs_in(client, app, idp):
    link("admin", SUB)
    c = new_client(app)
    r = oidc_login(c, idp, next="/orte")
    assert r.status_code == 303 and r.headers["location"] == "/orte"
    cookie = r.headers["set-cookie"].lower()
    assert "inventa_session=" in cookie and "httponly" in cookie and "samesite=lax" in cookie
    me = c.get("/api/auth/me").json()
    assert me["user"]["username"] == "admin" and me["oidc_linked"] is True and me["has_password"] is True
    # Nothing from the token overwrites local data.
    assert me["user"]["display_name"] == "Admin"


def test_unknown_sub_is_rejected(client, app, idp):
    c = new_client(app)
    r = oidc_login(c, idp)
    assert r.headers["location"].startswith("/login?") and error_of(r) == "unknown_user"
    assert c.get("/api/auth/me").status_code == 401


def test_new_session_id_after_login(client, app, idp):
    link("admin", SUB)
    old = client.cookies.get("inventa_session")
    client.follow_redirects = False
    oidc_login(client, idp)
    assert client.cookies.get("inventa_session") != old
    stale = new_client(app)
    stale.cookies.set("inventa_session", old)
    assert stale.get("/api/auth/me").status_code == 401


def test_wrong_state_is_rejected(client, app, idp):
    link("admin", SUB)
    c = new_client(app)
    _, code = start(c, idp)
    r = c.get("/auth/oidc/callback", params={"state": "forged", "code": code})
    assert error_of(r) == "expired"
    assert c.get("/api/auth/me").status_code == 401


def test_callback_from_another_browser_is_rejected(client, app, idp):
    """Login CSRF: the callback URL is useless without the cookie of the browser that started."""
    link("admin", SUB)
    state, code = start(new_client(app), idp)
    victim = new_client(app)
    r = victim.get("/auth/oidc/callback", params={"state": state, "code": code})
    assert error_of(r) == "expired"
    assert victim.get("/api/auth/me").status_code == 401


def test_state_is_single_use(client, app, idp):
    link("admin", SUB)
    c = new_client(app)
    state, code = start(c, idp)
    assert c.get("/auth/oidc/callback", params={"state": state, "code": code}).headers["location"] == "/"
    assert error_of(c.get("/auth/oidc/callback", params={"state": state, "code": code})) == "expired"


@pytest.mark.parametrize("override", [
    {"nonce": "other-nonce"},
    {"aud": "another-client"},
    {"iss": "https://evil.example.org/"},
    {"exp": int(time.time()) - 120, "iat": int(time.time()) - 600},
    {"iat": int(time.time()) + 600, "exp": int(time.time()) + 900},
])
def test_invalid_id_token_is_rejected(client, app, idp, override):
    link("admin", SUB)
    idp.claims = override
    c = new_client(app)
    assert error_of(oidc_login(c, idp)) == "failed"
    assert c.get("/api/auth/me").status_code == 401


def test_clock_skew_within_leeway_is_accepted(client, app, idp):
    link("admin", SUB)
    idp.claims = {"exp": int(time.time()) - 30}
    c = new_client(app)
    assert error_of(oidc_login(c, idp)) is None
    assert c.get("/api/auth/me").status_code == 200


def test_foreign_signature_is_rejected(client, app, idp):
    link("admin", SUB)
    idp.sign_key = RSAKey.generate_key(2048, parameters={"kid": "k1"})
    c = new_client(app)
    assert error_of(oidc_login(c, idp)) == "failed"


def test_key_rotation_reloads_jwks(client, app, idp):
    link("admin", SUB)
    c = new_client(app)
    assert error_of(oidc_login(c, idp)) is None
    assert idp.jwks_fetches == 1
    idp.key = idp.sign_key = RSAKey.generate_key(2048, parameters={"kid": "k2"})
    c = new_client(app)
    assert error_of(oidc_login(c, idp)) is None
    assert idp.jwks_fetches == 2


def test_provider_error_is_reported(client, app, idp):
    c = new_client(app)
    state, _ = start(c, idp)
    r = c.get("/auth/oidc/callback", params={"state": state, "error": "access_denied"})
    assert error_of(r) == "denied"


def test_disabled_user_is_rejected(client, app, idp, member):
    link("maria", SUB)
    users = {u["username"]: u for u in client.get("/api/admin/users").json()}
    client.patch(f"/api/admin/users/{users['maria']['id']}", json={"disabled": True})
    assert error_of(oidc_login(new_client(app), idp)) == "disabled"


def test_allowed_groups(client, app, idp, monkeypatch):
    link("admin", SUB)
    monkeypatch.setenv("OIDC_ALLOWED_GROUPS", "Familie")
    idp.claims = {"groups": ["Gäste"]}
    assert error_of(oidc_login(new_client(app), idp)) == "group"
    idp.claims = {"groups": ["Admins", "Familie"]}
    assert error_of(oidc_login(new_client(app), idp)) is None


# --- password login, switches, outage -------------------------------------------------


def test_password_login_still_works(client, app, idp):
    link("admin", SUB)
    c = new_client(app)
    assert c.post("/api/auth/login", json={"username": "admin", "password": ADMIN["password"]}).status_code == 200
    assert c.post("/api/auth/device", json={"username": "admin", "password": ADMIN["password"]}).status_code == 200


def test_without_oidc_enabled_no_button_and_no_routes(client, app):
    assert client.get("/api/setup/status").json()["oidc"] == {"enabled": False}
    c = new_client(app)
    assert c.get("/auth/oidc/login").status_code == 404
    assert c.get("/auth/oidc/callback", params={"state": "x", "code": "y"}).status_code == 404
    assert c.post("/api/auth/oidc/exchange", json={"code": "x", "verifier": "y"}).status_code == 404


def test_enabled_without_issuer_stays_off(client, monkeypatch):
    monkeypatch.setenv("OIDC_ENABLED", "true")
    assert client.get("/api/setup/status").json()["oidc"] == {"enabled": False}


def test_button_options(client, idp, monkeypatch):
    monkeypatch.setenv("OIDC_BUTTON_LABEL", "Familien-Login")
    assert client.get("/api/setup/status").json()["oidc"] == {"enabled": True, "button_label": "Familien-Login",
                                                              "only": False}


def test_provider_down_app_starts_and_password_login_works(anon, app, idp):
    idp.down = True
    r = anon.post("/api/setup", json={**ADMIN, "base_url": "https://inventa.example.org"})
    assert r.status_code == 200
    assert anon.get("/api/setup/status").json()["oidc"]["enabled"] is True
    c = new_client(app)
    assert c.post("/api/auth/login", json={"username": "admin", "password": ADMIN["password"]}).status_code == 200
    r = new_client(app).get("/auth/oidc/login")
    assert r.status_code == 303 and error_of(r) == "unavailable"
    # Back up: the next attempt loads the discovery (nothing cached from the failure).
    idp.down = False
    link("admin", SUB)
    assert error_of(oidc_login(new_client(app), idp)) is None


def test_oidc_only_keeps_admin_password_login(client, app, idp, member, monkeypatch):
    monkeypatch.setenv("OIDC_ONLY", "true")
    assert client.get("/api/setup/status").json()["oidc"]["only"] is True
    c = new_client(app)
    r = c.post("/api/auth/login", json={"username": "maria", "password": "maria-pass-1"})
    assert r.status_code == 403
    assert c.post("/api/auth/device", json={"username": "maria", "password": "maria-pass-1"}).status_code == 403
    assert c.post("/api/auth/login", json={"username": "admin", "password": ADMIN["password"]}).status_code == 200


def test_logout_is_local_by_default(client, app, idp):
    link("admin", SUB)
    c = new_client(app)
    oidc_login(c, idp)
    assert c.post("/api/auth/logout").json() == {"ok": True, "logout_url": None}


def test_rp_logout(client, app, idp, monkeypatch):
    monkeypatch.setenv("OIDC_RP_LOGOUT", "true")
    link("admin", SUB)
    c = new_client(app)
    oidc_login(c, idp)
    url = c.post("/api/auth/logout").json()["logout_url"]
    q = parse_qs(urlparse(url).query)
    assert url.startswith(ISSUER + "end-session/")
    assert q["id_token_hint"][0].count(".") == 2
    assert q["post_logout_redirect_uri"] == ["https://inventa.example.org/login"]
    assert c.get("/api/auth/me").status_code == 401


def test_app_base_url_wins(client, app, idp, monkeypatch):
    monkeypatch.setenv("APP_BASE_URL", "https://inventa.techkev.de/")
    r = new_client(app).get("/auth/oidc/login")
    q = parse_qs(urlparse(r.headers["location"]).query)
    assert q["redirect_uri"] == ["https://inventa.techkev.de/auth/oidc/callback"]


# --- linking ---------------------------------------------------------------------------


def test_link_and_unlink_cli(client, app, idp, capsys):
    from inventa.cli import main

    with pytest.raises(SystemExit):
        link("amelie", SUB)  # unknown user, no --create
    link("amelie", SUB, "--create", "--display-name", "Amelie")
    # Created without password: no password login, but OIDC works.
    assert new_client(app).post("/api/auth/login", json={"username": "amelie", "password": ""}).status_code in (401, 422)
    c = new_client(app)
    oidc_login(c, idp)
    me = c.get("/api/auth/me").json()
    assert me["user"]["display_name"] == "Amelie" and me["user"]["role"] == "member"
    assert me["has_password"] is False

    with pytest.raises(SystemExit):
        link("admin", SUB)  # sub already belongs to amelie
    main(["list-oidc"])
    assert f"amelie\t{SUB}\t{ISSUER}" in capsys.readouterr().out
    main(["unlink-oidc", "amelie"])
    assert error_of(oidc_login(new_client(app), idp)) == "unknown_user"


def test_relink_replaces_old_sub(client, app, idp):
    link("admin", "b" * 64)
    link("admin", SUB)
    assert error_of(oidc_login(new_client(app), idp)) is None


def test_self_link_from_profile(client, app, idp, member):
    client.follow_redirects = False
    r = oidc_login(client, idp, link="1")
    assert r.headers["location"] == "/?oidc=linked"
    assert client.get("/api/auth/me").json()["oidc_linked"] is True
    # The same Authentik account cannot be linked to a second user.
    member.follow_redirects = False
    assert error_of(oidc_login(member, idp, link="1")) == "linked_elsewhere"
    # Now it logs in as admin.
    c = new_client(app)
    oidc_login(c, idp)
    assert c.get("/api/auth/me").json()["user"]["username"] == "admin"
    # Unlink own: allowed with a password.
    assert client.delete("/api/auth/oidc/link").status_code == 200
    assert client.get("/api/auth/me").json()["oidc_linked"] is False


def test_self_link_needs_login(app, client, idp):
    r = new_client(app).get("/auth/oidc/login", params={"link": "1"})
    assert r.headers["location"].startswith("/login")


def test_passwordless_user_cannot_unlink_self(client, app, idp):
    link("amelie", SUB, "--create")
    c = new_client(app)
    oidc_login(c, idp)
    assert c.delete("/api/auth/oidc/link").status_code == 409


def test_admin_users_show_link_and_unlink(client, idp):
    r = client.post("/api/admin/users", json={"username": "amelie", "display_name": "Amelie"})
    assert r.status_code == 200
    link("amelie", SUB)
    users = {u["username"]: u for u in client.get("/api/admin/users").json()}
    assert users["amelie"]["oidc_linked"] is True and users["amelie"]["has_password"] is False
    assert users["admin"]["oidc_linked"] is False and users["admin"]["has_password"] is True
    assert client.delete(f"/api/admin/users/{users['amelie']['id']}/oidc").status_code == 200
    users = {u["username"]: u for u in client.get("/api/admin/users").json()}
    assert users["amelie"]["oidc_linked"] is False


def test_deleting_user_frees_the_sub(client, idp):
    r = client.post("/api/admin/users", json={"username": "amelie"})
    link("amelie", SUB)
    assert client.delete(f"/api/admin/users/{r.json()['id']}").status_code == 200
    link("admin", SUB)


# --- Android -----------------------------------------------------------------------------


def android_code(c: TestClient, idp: FakeIdp, verifier: str, scheme="de.techkev.inventa") -> str:
    r = oidc_login(c, idp, client="android", scheme=scheme, challenge=oidc.s256(verifier))
    location = r.headers["location"]
    assert location.startswith(f"{scheme}://oidc?")
    return parse_qs(urlparse(location).query)["code"][0]


def test_android_code_exchange(client, app, idp):
    link("admin", SUB)
    verifier = oidc.random_token()
    code = android_code(new_client(app), idp, verifier)
    api = new_client(app)
    r = api.post("/api/auth/oidc/exchange", json={"code": code, "verifier": verifier, "device_name": "Pixel"})
    assert r.status_code == 200, r.text
    token = r.json()["token"]
    assert token.startswith("inv_") and r.json()["user"]["username"] == "admin"
    me = TestClient(app, headers={"authorization": f"Bearer {token}"}).get("/api/auth/me").json()
    assert me["device_id"] == r.json()["device_id"]
    # One-time: the same code does not work twice.
    assert api.post("/api/auth/oidc/exchange", json={"code": code, "verifier": verifier}).status_code == 401


def test_android_code_needs_the_verifier(client, app, idp):
    link("admin", SUB)
    code = android_code(new_client(app), idp, oidc.random_token(), scheme="de.techkev.inventa.debug")
    r = new_client(app).post("/api/auth/oidc/exchange", json={"code": code, "verifier": oidc.random_token()})
    assert r.status_code == 401


def test_android_code_expires(client, app, idp, monkeypatch):
    link("admin", SUB)
    verifier = oidc.random_token()
    code = android_code(new_client(app), idp, verifier)
    real = time.monotonic
    monkeypatch.setattr(oidc.time, "monotonic", lambda: real() + 61)
    assert new_client(app).post("/api/auth/oidc/exchange", json={"code": code, "verifier": verifier}).status_code == 401


def test_android_errors_go_back_to_the_app(client, app, idp):
    r = oidc_login(new_client(app), idp, client="android", scheme="de.techkev.inventa",
                   challenge=oidc.s256("v" * 43))
    assert r.headers["location"] == "de.techkev.inventa://oidc?error=unknown_user"


def test_android_only_own_schemes(client, app, idp):
    c = new_client(app)
    assert c.get("/auth/oidc/login", params={"client": "android", "scheme": "evil",
                                             "challenge": oidc.s256("x")}).status_code == 400
    assert c.get("/auth/oidc/login", params={"client": "android", "scheme": "de.techkev.inventa",
                                             "challenge": "short"}).status_code == 400
