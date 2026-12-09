import io

import pytest
from fastapi.testclient import TestClient
from PIL import Image


@pytest.fixture()
def data_dir(tmp_path, monkeypatch):
    monkeypatch.setenv("INVENTA_DATA_DIR", str(tmp_path / "data"))
    monkeypatch.setenv("INVENTA_STATIC_DIR", str(tmp_path / "static"))
    from inventa import auth

    auth.login_limiter._hits.clear()
    return tmp_path / "data"


@pytest.fixture()
def app(data_dir):
    from inventa.main import create_app

    return create_app()


@pytest.fixture()
def anon(app):
    with TestClient(app, headers={"x-inventa-csrf": "1"}) as c:
        yield c


ADMIN = {"username": "admin", "password": "correct-horse", "display_name": "Admin"}


@pytest.fixture()
def client(anon):
    r = anon.post("/api/setup", json={**ADMIN, "base_url": "https://inventa.example.org"})
    assert r.status_code == 200, r.text
    return anon


@pytest.fixture()
def member(client, app):
    """Second client logged in as a member."""
    r = client.post("/api/admin/users", json={"username": "maria", "password": "maria-pass-1", "role": "member"})
    assert r.status_code == 200, r.text
    c = TestClient(app, headers={"x-inventa-csrf": "1"})
    r = c.post("/api/auth/login", json={"username": "maria", "password": "maria-pass-1"})
    assert r.status_code == 200, r.text
    return c


def jpeg_bytes(color=(200, 30, 30), size=(1600, 1200)) -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", size, color).save(buf, "JPEG")
    return buf.getvalue()


@pytest.fixture()
def jpeg():
    return jpeg_bytes
