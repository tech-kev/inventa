from fastapi.testclient import TestClient

from tests.conftest import ADMIN


def test_fresh_install_needs_setup(anon, data_dir):
    r = anon.get("/api/setup/status")
    assert r.json()["setup_complete"] is False
    assert (data_dir / "secret.key").exists()
    assert anon.get("/api/locations").status_code == 401


def test_setup_once(client):
    assert client.get("/api/auth/me").json()["user"]["role"] == "admin"
    r = client.post("/api/setup", json={**ADMIN, "username": "evil", "base_url": "https://x.org"})
    assert r.status_code == 409


def test_setup_seeds_location_types(client):
    names = [t["name"] for t in client.get("/api/location-types").json()]
    assert names[:3] == ["Box", "Regalfach", "Regal"]
    assert "Freifläche" in names


def test_login_logout(client, app):
    c = TestClient(app, headers={"x-inventa-csrf": "1"})
    assert c.post("/api/auth/login", json={"username": "admin", "password": "wrong-pass"}).status_code == 401
    r = c.post("/api/auth/login", json={"username": "ADMIN", "password": ADMIN["password"]})
    assert r.status_code == 200
    cookie = r.headers["set-cookie"].lower()
    assert "httponly" in cookie and "samesite=lax" in cookie
    assert c.get("/api/auth/me").status_code == 200
    c.post("/api/auth/logout")
    assert c.get("/api/auth/me").status_code == 401


def test_login_rate_limit(client, app):
    c = TestClient(app, headers={"x-inventa-csrf": "1"})
    for _ in range(10):
        c.post("/api/auth/login", json={"username": "admin", "password": "nope-nope"})
    r = c.post("/api/auth/login", json={"username": "admin", "password": ADMIN["password"]})
    assert r.status_code == 429


def test_rate_limiter_forgets_old_keys(monkeypatch):
    from inventa import auth

    clock = [1000.0]
    monkeypatch.setattr(auth.time, "monotonic", lambda: clock[0])
    limiter = auth.RateLimiter(max_attempts=2, window_s=60)
    limiter.hit("ip:1")
    limiter.hit("ip:1")
    assert limiter.blocked("ip:1") > 0
    assert limiter.blocked("user:never-failed") == 0
    assert set(limiter._hits) == {"ip:1"}  # a check alone stores nothing
    clock[0] += 61
    limiter.hit("ip:2")
    assert set(limiter._hits) == {"ip:2"}  # keys without hits in the window are dropped
    assert limiter.blocked("ip:1") == 0


def test_version_matches_package(client):
    import tomllib
    from pathlib import Path

    project = tomllib.loads((Path(__file__).parents[1] / "pyproject.toml").read_text())["project"]
    assert client.get("/api/health").json()["version"] == project["version"] != "0.1.0"


def test_csrf_header_required_for_cookie_writes(client, app):
    c = TestClient(app)
    c.cookies = client.cookies
    r = c.post("/api/locations", json={"name": "Keller"})
    assert r.status_code == 403
    assert c.get("/api/locations").status_code == 200


def test_device_token_flow(client, app):
    r = client.post("/api/auth/device", json={"username": "admin", "password": ADMIN["password"],
                                              "device_name": "Pixel"})
    assert r.status_code == 200
    token = r.json()["token"]
    app_client = TestClient(app)
    h = {"Authorization": f"Bearer {token}"}
    # Bearer requests need no CSRF header.
    assert app_client.post("/api/locations", json={"name": "Keller"}, headers=h).status_code == 200
    devices = client.get("/api/admin/devices").json()
    assert devices[0]["name"] == "Pixel"
    assert "token" not in devices[0] and "token_hash" not in devices[0]
    client.delete(f"/api/admin/devices/{devices[0]['id']}")
    assert app_client.get("/api/locations", headers=h).status_code == 401


def test_password_reset_revokes_devices(client, member, app):
    r = client.post("/api/auth/device", json={"username": "maria", "password": "maria-pass-1"})
    token = r.json()["token"]
    users = {u["username"]: u for u in client.get("/api/admin/users").json()}
    client.patch(f"/api/admin/users/{users['maria']['id']}", json={"password": "new-password-1"})
    assert TestClient(app).get("/api/locations", headers={"Authorization": f"Bearer {token}"}).status_code == 401
    assert member.get("/api/auth/me").status_code == 401


def test_me_reports_upload_limit(client, member):
    assert client.get("/api/auth/me").json()["max_upload_mb"] == 25
    client.patch("/api/admin/settings", json={"values": {"max_upload_mb": 40}})
    assert member.get("/api/auth/me").json()["max_upload_mb"] == 40


def test_users_list_last_active(client, member, app):
    users = {u["username"]: u for u in client.get("/api/admin/users").json()}
    assert users["admin"]["last_active"] is not None  # web login session
    assert users["maria"]["last_active"] is not None
    r = client.post("/api/auth/device", json={"username": "maria", "password": "maria-pass-1", "device_name": "Pixel"})
    token = r.json()["token"]
    app_client = TestClient(app)
    app_client.get("/api/locations", headers={"Authorization": f"Bearer {token}"})
    before = users["maria"]["last_active"]
    after = {u["username"]: u for u in client.get("/api/admin/users").json()}["maria"]["last_active"]
    assert after >= before and after.endswith("Z")


def test_last_admin_cannot_be_demoted(client):
    me = client.get("/api/auth/me").json()["user"]
    r = client.patch(f"/api/admin/users/{me['id']}", json={"role": "member"})
    assert r.status_code == 409
