import json
from datetime import timedelta

import pytest
from fastapi.testclient import TestClient

from inventa.services.ai import batch, client, pipeline
from tests.test_ai import KEY, entry, make_items


class FakeOpenRouter:
    """Fake for client.request covering /batches."""

    def __init__(self):
        self.created = []
        self.status = "in_progress"
        self.deleted = []
        self.fail_create = False
        self.drop = set()

    def __call__(self, method, path, api_key, referer=None, **kw):
        if method == "POST" and path == "/batches":
            if self.fail_create:
                raise client.AiError("OpenRouter 400: model lacks batch support", 400)
            self.created.append(kw["json"])
            return {"id": "batch_1", "status": "validating"}
        if method == "GET" and path == "/batches/batch_1":
            out = {"id": "batch_1", "status": self.status}
            if self.status == "completed":
                out["results"] = [self._result(r) for r in self.created[-1]["requests"]]
            return out
        if method == "DELETE":
            self.deleted.append(path)
            return {}
        raise AssertionError((method, path))

    def _result(self, req):
        ids = req["custom_id"].split(":", 2)[2].split(",")
        items = [entry(i, name=f"Batch {i[-4:]}") for i in ids if i not in self.drop]
        return {"custom_id": req["custom_id"], "response": {"status_code": 200, "body": {
            "model": req["body"]["model"], "choices": [{"message": {"content": json.dumps({"items": items})}}],
            "usage": {"cost": 0.001, "prompt_tokens": 500, "completion_tokens": 50}}}}


@pytest.fixture()
def fake(client, monkeypatch):
    batch.reset_state()
    client.patch("/api/admin/settings", json={"openrouter_api_key": KEY, "values": {
        "ai_trigger": "manual", "ai_batch_enabled": True, "ai_images_per_request": 2}})
    f = FakeOpenRouter()
    monkeypatch.setattr(client_module, "request", f)
    monkeypatch.setattr(client_module, "batch_model_id", lambda model: f"{model}:batch")
    monkeypatch.setattr(client_module, "chat", lambda *a, **k: pytest.fail("direct request in batch mode"))
    return f


client_module = client


def urls_of(payload):
    return [p["image_url"]["url"] for r in payload["requests"] for p in r["body"]["messages"][1]["content"]
            if p["type"] == "image_url"]


def test_batch_submit_uses_signed_urls(client, fake, jpeg, app):
    ids = make_items(client, jpeg, 3)
    stats = pipeline.run_once(force=True)
    assert stats == {"batch": "batch_1", "items": 3, "requests": 2}
    payload = fake.created[0]
    assert list(payload)[:2] == ["endpoint", "model"] and payload["model"].endswith(":batch")
    urls = urls_of(payload)
    assert len(urls) == 3 and all(u.startswith("https://inventa.example.org/ai-img/") and u.endswith(".jpg") for u in urls)
    # Reachable without login, AI version only.
    anon = TestClient(app)
    path = urls[0].removeprefix("https://inventa.example.org")
    r = anon.get(path)
    assert r.status_code == 200 and r.headers["content-type"] == "image/jpeg"
    from io import BytesIO

    from PIL import Image
    assert max(Image.open(BytesIO(r.content)).size) == 1024
    # Items in a running batch are not queued again.
    assert pipeline.run_once(force=True) == {"skipped": "nichts fällig"}
    assert client.get("/api/inbox/stats").json()["batch_active_items"] == 3
    assert all(client.get(f"/api/items/{i}").json()["status"] == "ai_pending" for i in ids)


def test_tokens_are_stored_hashed(client, fake, jpeg, data_dir):
    import sqlite3

    make_items(client, jpeg, 1)
    pipeline.run_once(force=True)
    token = urls_of(fake.created[0])[0].rsplit("/", 1)[1].removesuffix(".jpg")
    assert len(token) >= 43  # 256 bit base62
    con = sqlite3.connect(data_dir / "inventa.db")
    rows = [r[0] for r in con.execute("SELECT token_hash FROM ai_image_tokens")]
    assert token not in rows and len(rows) == 1


def test_poll_completes_and_revokes(client, fake, jpeg, app):
    ids = make_items(client, jpeg, 3)
    fake.drop = {ids[2]}
    pipeline.run_once(force=True)
    url = urls_of(fake.created[0])[0].removeprefix("https://inventa.example.org")
    anon = TestClient(app)
    assert batch.poll(force=True) == 0  # still running
    fake.status = "completed"
    assert batch.poll(force=True) == 1
    assert anon.get(url).status_code == 404  # revoked immediately
    assert client.get(f"/api/items/{ids[0]}").json()["status"] == "suggested"
    assert client.get(f"/api/items/{ids[2]}").json()["status"] == "ai_pending"  # requeued
    job = client.get("/api/admin/ai/jobs").json()[0]
    assert job["mode"] == "batch" and job["status"] == "partial" and job["cost_usd"] == pytest.approx(0.002)
    assert fake.deleted == ["/batches/batch_1"]


def test_failed_batch_revokes_and_falls_back(client, fake, jpeg, app, monkeypatch):
    ids = make_items(client, jpeg, 1)
    pipeline.run_once(force=True)
    url = urls_of(fake.created[0])[0].removeprefix("https://inventa.example.org")
    fake.status = "failed"
    batch.poll(force=True)
    assert TestClient(app).get(url).status_code == 404
    assert client.get("/api/admin/ai/jobs").json()[0]["status"] == "failed"
    # Next run uses a direct request instead.
    called = []
    monkeypatch.setattr(client_module, "chat", lambda key, payload, ref=None: called.append(payload) or {
        "choices": [{"message": {"content": json.dumps({"items": [entry(ids[0])]})}}], "usage": {"cost": 0.01}})
    pipeline.run_once(force=True)
    assert called and client.get(f"/api/items/{ids[0]}").json()["status"] == "suggested"
    assert "fehlgeschlagen" in client.get("/api/inbox/stats").json()["batch_note"]


def test_no_batch_variant_falls_back(client, fake, jpeg, monkeypatch):
    make_items(client, jpeg, 1)
    monkeypatch.setattr(client_module, "batch_model_id", lambda model: None)
    monkeypatch.setattr(client_module, "chat", lambda *a, **k: {"choices": [{"message": {"content": "{}"}}], "usage": {}})
    stats = pipeline.run_once(force=True)
    assert stats["jobs"] == 1 and fake.created == []
    assert "keinen Batch-Endpoint" in client.get("/api/inbox/stats").json()["batch_note"]


def test_submission_error_falls_back_and_revokes(client, fake, jpeg, app, monkeypatch, data_dir):
    import sqlite3

    make_items(client, jpeg, 1)
    fake.fail_create = True
    monkeypatch.setattr(client_module, "chat", lambda *a, **k: {"choices": [{"message": {"content": "{}"}}], "usage": {}})
    stats = pipeline.run_once(force=True)
    assert stats["jobs"] == 1
    con = sqlite3.connect(data_dir / "inventa.db")
    assert con.execute("SELECT COUNT(*) FROM ai_image_tokens WHERE revoked_at IS NULL").fetchone()[0] == 0


def test_http_base_url_falls_back(client, fake, jpeg, monkeypatch):
    client.patch("/api/admin/settings", json={"values": {"base_url": "http://192.168.0.10:8080"}})
    make_items(client, jpeg, 1)
    monkeypatch.setattr(client_module, "chat", lambda *a, **k: {"choices": [{"message": {"content": "{}"}}], "usage": {}})
    assert pipeline.run_once(force=True)["jobs"] == 1 and fake.created == []


def test_expired_and_unknown_tokens(client, app, jpeg):
    from inventa.db import WriteSession
    from inventa.models import AiImageToken, Photo, utcnow

    item = client.post("/api/items", json={}).json()
    photo = client.post(f"/api/items/{item['id']}/photos", files={"file": ("a.jpg", jpeg(), "image/jpeg")}).json()
    with WriteSession() as db:
        valid = batch.issue_token(db, photo["id"], None, 48)
        expired = batch.issue_token(db, photo["id"], None, 1)
        db.commit()
        for row in db.query(AiImageToken).all():
            if row.expires_at < utcnow() + timedelta(hours=2):
                row.expires_at = utcnow() - timedelta(minutes=1)
        db.commit()
    anon = TestClient(app)
    assert anon.get(f"/ai-img/{valid}.jpg").status_code == 200
    assert anon.get(f"/ai-img/{expired}.jpg").status_code == 404
    assert anon.get(f"/ai-img/{valid[:-1]}X.jpg").status_code == 404
    assert anon.get("/ai-img/..%2F..%2Fsecret.key.jpg").status_code == 404
    _ = Photo
