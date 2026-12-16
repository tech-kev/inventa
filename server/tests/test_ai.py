import json
import logging

import pytest

from inventa.services.ai import client, pipeline, schema

KEY = "sk-or-v1-testkeytestkeytestkey9876"


def entry(item_id, name="Hammer", conf=0.9, **kw):
    return {"item_id": item_id, "name": name, "description": "Ein Hammer", "category": "Werkzeug",
            "tags": ["Werkzeug", "hammer"], "synonyms": ["Fäustel"], "confidence": conf, **kw}


# --- validation -----------------------------------------------------------------


def test_validate_accepts_valid_and_requeues_missing():
    content = json.dumps({"items": [entry("a"), entry("zzz")]})
    valid, retry = schema.validate_response(content, ["a", "b"])
    assert set(valid) == {"a"} and retry == ["b"]


def test_validate_rejects_broken_entries():
    bad = [
        {"item_id": "a", "name": "", "description": "", "category": "", "tags": [], "synonyms": [], "confidence": 1},
        {**entry("b"), "tags": "kein array"},
        {**entry("c"), "confidence": "hoch"},
        {**entry("d"), "confidence": True},
    ]
    valid, retry = schema.validate_response(json.dumps({"items": bad}), ["a", "b", "c", "d"])
    assert valid == {} and retry == ["a", "b", "c", "d"]


def test_validate_handles_garbage_and_fences():
    assert schema.validate_response("das ist kein json", ["a"]) == ({}, ["a"])
    assert schema.validate_response(None, ["a"]) == ({}, ["a"])
    fenced = "```json\n" + json.dumps({"items": [entry("a", conf=1.7)]}) + "\n```"
    valid, retry = schema.validate_response(fenced, ["a"])
    assert valid["a"]["confidence"] == 1.0 and retry == []


def test_validate_ignores_duplicates_and_cleans_tags():
    content = {"items": [entry("a", name="Erster", tags=["X", "x", " y "]), entry("a", name="Zweiter")]}
    valid, _ = schema.validate_response(content, ["a"])
    assert valid["a"]["name"] == "Erster" and valid["a"]["tags"] == ["X", "y"]


def test_schema_is_strict():
    rf = schema.response_format()
    assert rf["json_schema"]["strict"] is True
    item = rf["json_schema"]["schema"]["properties"]["items"]["items"]
    assert item["additionalProperties"] is False and set(item["required"]) == set(item["properties"])


# --- pipeline -------------------------------------------------------------------


@pytest.fixture()
def ai_client(client, monkeypatch, jpeg):
    """Admin client with key set and a fake OpenRouter."""
    client.patch("/api/admin/settings", json={"openrouter_api_key": KEY,
                                              "values": {"ai_trigger": "manual", "ai_images_per_request": 2}})
    calls = []

    def fake_chat(api_key, payload, referer=None):
        calls.append(payload)
        users = payload["messages"][1]["content"]
        ids = [line.split(": ", 1)[1] for part in users if part["type"] == "text"
               for line in part["text"].splitlines() if line.startswith("item_id: ")]
        behaviour = fake_chat.behaviour
        if behaviour == "error":
            raise client_mod.AiError("OpenRouter 500: boom", 500)
        items = [entry(i, name=f"Ding {i[-4:]}") for i in ids]
        if behaviour == "drop_last":
            items = items[:-1]
        return {"model": payload["model"], "choices": [{"message": {"content": json.dumps({"items": items})}}],
                "usage": {"cost": 0.0123, "prompt_tokens": 1000, "completion_tokens": 100}}

    client_mod = client_mod_ref
    fake_chat.behaviour = "ok"
    monkeypatch.setattr(client_mod_ref, "chat", fake_chat)
    client.fake = fake_chat
    client.calls = calls
    return client


client_mod_ref = client


def make_items(c, jpeg, n, note=""):
    loc = c.post("/api/locations", json={"name": "Keller"}).json()
    ids = []
    for i in range(n):
        item = c.post("/api/items", json={"location_id": loc["id"], "user_note": note}).json()
        c.post(f"/api/items/{item['id']}/photos", files={"file": ("a.jpg", jpeg(), "image/jpeg")})
        ids.append(item["id"])
    return ids


def test_direct_run_creates_suggestions(ai_client, jpeg):
    ids = make_items(ai_client, jpeg, 3, note="Ladegerät für Bosch 18V Akku")
    stats = pipeline.run_once(force=True)
    assert stats["jobs"] == 2 and stats["suggested"] == 3  # 2 images per request
    first = ai_client.calls[0]
    texts = [p["text"] for p in first["messages"][1]["content"] if p["type"] == "text"]
    assert any("Nutzer-Notiz: Ladegerät für Bosch 18V Akku" in t and "Ort: #001 Keller" in t for t in texts)
    assert sum(1 for p in first["messages"][1]["content"] if p["type"] == "image_url") == 2
    assert first["messages"][1]["content"][2]["image_url"]["url"].startswith("data:image/jpeg;base64,")
    assert first["response_format"]["type"] == "json_schema"
    assert first["messages"][0]["role"] == "system"
    inbox = ai_client.get("/api/inbox").json()
    assert {i["id"] for i in inbox} == set(ids)
    assert inbox[0]["suggestion"]["tags"] == ["Werkzeug", "hammer"]
    costs = ai_client.get("/api/admin/ai/costs").json()
    assert costs["current_month_usd"] == pytest.approx(0.0246)


def test_missing_entries_are_requeued_then_given_up(ai_client, jpeg):
    ai_client.patch("/api/admin/settings", json={"values": {"ai_max_attempts": 2, "ai_images_per_request": 8}})
    ids = make_items(ai_client, jpeg, 2)
    ai_client.fake.behaviour = "drop_last"
    pipeline.run_once(force=True)
    assert ai_client.get(f"/api/items/{ids[0]}").json()["status"] == "suggested"
    assert ai_client.get(f"/api/items/{ids[1]}").json()["status"] == "ai_pending"
    pipeline.run_once(force=True)  # second attempt fails again -> give up
    assert ai_client.get(f"/api/items/{ids[1]}").json()["status"] == "new"
    assert pipeline.run_once(force=True) == {"skipped": "nichts fällig"}


def test_http_error_counts_as_attempt(ai_client, jpeg):
    ids = make_items(ai_client, jpeg, 1)
    ai_client.fake.behaviour = "error"
    stats = pipeline.run_once(force=True)
    assert stats["errors"]
    jobs = ai_client.get("/api/admin/ai/jobs").json()
    assert jobs[0]["status"] == "failed" and KEY not in json.dumps(jobs)
    assert ai_client.get(f"/api/items/{ids[0]}").json()["status"] == "ai_pending"


def test_budget_pauses_pipeline(ai_client, jpeg):
    ai_client.patch("/api/admin/settings", json={"values": {"ai_monthly_budget_usd": 0.01, "ai_images_per_request": 1}})
    make_items(ai_client, jpeg, 3)
    stats = pipeline.run_once(force=True)
    assert stats["jobs"] == 1  # 0.0123 > 0.01 -> paused after the first request
    s = ai_client.get("/api/inbox/stats").json()
    assert s["paused"] and "Monatsbudget" in s["pause_reason"] and s["pending"] == 2
    assert ai_client.post("/api/inbox/analyze").status_code == 409


def test_no_key_pauses(client):
    s = client.get("/api/inbox/stats").json()
    assert s["paused"] and "API-Key" in s["pause_reason"]


def test_auto_trigger_rules(ai_client, jpeg, data_dir):
    from datetime import timedelta

    from inventa.db import SessionLocal
    from inventa.models import utcnow

    ai_client.patch("/api/admin/settings", json={"values": {"ai_trigger": "auto", "ai_trigger_count": 3,
                                                            "ai_trigger_idle_minutes": 10}})
    make_items(ai_client, jpeg, 2)
    with SessionLocal() as db:
        entries = pipeline.queue(db)
        assert not pipeline.due(db, entries)  # 2 < 3 and just uploaded
        assert pipeline.due(db, entries, now=utcnow() + timedelta(minutes=11))
    make_items(ai_client, jpeg, 1)
    with SessionLocal() as db:
        assert pipeline.due(db, pipeline.queue(db))
    assert pipeline.run_once()["suggested"] == 3


def test_manual_mode_waits_for_button(ai_client, jpeg):
    make_items(ai_client, jpeg, 1)
    assert pipeline.run_once() == {"skipped": "nichts fällig"}
    r = ai_client.post("/api/inbox/analyze").json()
    assert r["queued"] == 1
    assert pipeline.run_once()["suggested"] == 1


def test_bulk_confirm_respects_threshold_and_user_fields(ai_client, jpeg):
    ids = make_items(ai_client, jpeg, 2)
    pipeline.run_once(force=True)
    ai_client.patch(f"/api/items/{ids[0]}", json={"name": "Mein eigener Name"})
    r = ai_client.post("/api/inbox/confirm", json={"item_ids": ids, "min_confidence": 0.85}).json()
    assert set(r["confirmed"]) == set(ids)
    a = ai_client.get(f"/api/items/{ids[0]}").json()
    b = ai_client.get(f"/api/items/{ids[1]}").json()
    assert a["name"] == "Mein eigener Name" and a["status"] == "confirmed" and a["tags"] == ["hammer", "Werkzeug"]
    assert b["name"].startswith("Ding") and b["synonyms"] == ["Fäustel"]
    # Confirmed items are now searchable by AI tags.
    assert len(ai_client.get("/api/search", params={"q": "fäustel"}).json()["items"]) == 2


def test_suggestions_reach_the_app_via_sync(ai_client, jpeg):
    make_items(ai_client, jpeg, 1)
    pipeline.run_once(force=True)
    changes = ai_client.get("/api/sync/pull", params={"since": 0}).json()["changes"]
    assert any(c["entity"] == "ai_suggestion" for c in changes)


def test_api_key_never_logged(ai_client, jpeg, caplog):
    caplog.set_level(logging.DEBUG)
    make_items(ai_client, jpeg, 1)
    pipeline.run_once(force=True)
    assert KEY not in caplog.text
    assert KEY not in ai_client.get("/api/admin/settings").text


def test_models_endpoint_filters_vision_models(client, monkeypatch):
    fake = [
        {"id": "a/vision", "name": "Vision", "architecture": {"input_modalities": ["text", "image"], "output_modalities": ["text"]},
         "pricing": {"prompt": "0.0000001", "completion": "0.0000004"}, "supported_parameters": ["structured_outputs"]},
        {"id": "a/vision:batch", "architecture": {"input_modalities": ["image"], "output_modalities": ["text"]}, "pricing": {}},
        {"id": "b/textonly", "architecture": {"input_modalities": ["text"], "output_modalities": ["text"]}, "pricing": {}},
        {"id": "c/imagegen", "architecture": {"input_modalities": ["image"], "output_modalities": ["image"]}, "pricing": {}},
    ]
    monkeypatch.setattr(client_mod_ref, "list_models", lambda force=False: fake)
    models = client.get("/api/admin/ai/models").json()
    assert [m["id"] for m in models] == ["a/vision"]
    assert models[0]["batch"] is True and models[0]["prompt_per_mtok"] == pytest.approx(0.1)


# --- web inbox: re-analyse, confirm with edits ------------------------------------


def test_reanalyze_single_item_with_hint(ai_client, jpeg):
    ids = make_items(ai_client, jpeg, 3)
    pipeline.run_once(force=True)
    ai_client.calls.clear()
    # Another item waits for the (manual) trigger; only the re-analysed one is sent.
    waiting = make_items(ai_client, jpeg, 1)
    r = ai_client.post(f"/api/items/{ids[0]}/reanalyze", json={"hint": "Name: Akku Bosch 18V; Kategorie: Elektro"})
    assert r.status_code == 200, r.text
    assert r.json()["status"] == "ai_pending"
    assert ids[0] not in {i["id"] for i in ai_client.get("/api/inbox").json()}

    stats = pipeline.run_once()
    assert stats["suggested"] == 1 and len(ai_client.calls) == 1
    texts = [p["text"] for p in ai_client.calls[0]["messages"][1]["content"] if p["type"] == "text"]
    assert any(f"item_id: {ids[0]}" in t and "Korrektur des Nutzers" in t and "Akku Bosch 18V" in t for t in texts)
    assert not any(f"item_id: {waiting[0]}" in t for t in texts)
    item = ai_client.get(f"/api/items/{ids[0]}").json()
    assert item["status"] == "suggested"
    # The hint is used once; a later analysis starts without it.
    from inventa.db import SessionLocal
    from inventa.models import Item

    with SessionLocal() as db:
        assert db.get(Item, ids[0]).ai_hint == ""
    history = ai_client.get(f"/api/items/{ids[0]}/history").json()
    assert any("neu analysieren" in h["summary"] for h in history)


def test_reanalyze_respects_pause_and_needs_photo(ai_client, jpeg):
    ids = make_items(ai_client, jpeg, 1)
    bare = ai_client.post("/api/items", json={"name": "Ohne Foto"}).json()
    assert ai_client.post(f"/api/items/{bare['id']}/reanalyze", json={}).status_code == 409
    ai_client.patch("/api/admin/settings", json={"values": {"ai_enabled": False}})
    r = ai_client.post(f"/api/items/{ids[0]}/reanalyze", json={})
    assert r.status_code == 409 and "ausgeschaltet" in r.json()["detail"]
    assert ai_client.post("/api/items/unknown/reanalyze", json={}).status_code == 404


def test_reanalyze_in_batch_mode_goes_through_batch(ai_client, jpeg, monkeypatch):
    from inventa.services.ai import batch as batch_mod

    ids = make_items(ai_client, jpeg, 1)
    pipeline.run_once(force=True)
    ai_client.patch("/api/admin/settings", json={"values": {"ai_batch_enabled": True}})
    submitted = []
    monkeypatch.setattr(batch_mod, "submit", lambda entries, *a, **kw: submitted.append([e.item_id for e in entries]) or {"batch": 1})
    ai_client.post(f"/api/items/{ids[0]}/reanalyze", json={"hint": "Hammer"})
    assert pipeline.run_once() == {"batch": 1}
    assert submitted == [[ids[0]]]


def test_confirm_with_edits_and_undo(ai_client, jpeg):
    """The inbox confirms with one PATCH (fields + status) and undoes with another."""
    ids = make_items(ai_client, jpeg, 1)
    pipeline.run_once(force=True)
    before = ai_client.get(f"/api/items/{ids[0]}").json()
    r = ai_client.patch(f"/api/items/{ids[0]}", json={
        "name": "Akkuschrauber", "category": "Werkzeug", "quantity": 2, "description": "Grün",
        "tags": ["Bosch"], "synonyms": ["Bohrschrauber"], "status": "confirmed"})
    assert r.status_code == 200
    item = r.json()
    assert item["status"] == "confirmed" and item["name"] == "Akkuschrauber" and item["quantity"] == 2
    assert item["tags"] == ["Bosch"] and item["synonyms"] == ["Bohrschrauber"]
    assert ids[0] not in {i["id"] for i in ai_client.get("/api/inbox").json()}
    # Undo: previous values and back to the suggestion.
    ai_client.patch(f"/api/items/{ids[0]}", json={
        "name": before["name"], "category": before["category"], "quantity": before["quantity"],
        "description": before["description"], "tags": before["tags"], "synonyms": before["synonyms"],
        "status": "suggested"})
    inbox = ai_client.get("/api/inbox").json()
    assert [i["id"] for i in inbox] == ids and inbox[0]["suggestion"]["name"].startswith("Ding")
    assert inbox[0]["name"] == "" and inbox[0]["quantity"] == 1


def test_analyze_now_takes_stalled_unnamed_items_along(ai_client, jpeg):
    ai_client.patch("/api/admin/settings", json={"values": {"ai_max_attempts": 1, "ai_images_per_request": 8}})
    ids = make_items(ai_client, jpeg, 3)
    named = ids[2]
    ai_client.patch(f"/api/items/{named}", json={"name": "Hammer"})
    ai_client.fake.behaviour = "error"
    pipeline.run_once(force=True)  # one attempt allowed -> all give up
    assert {ai_client.get(f"/api/items/{i}").json()["status"] for i in ids} == {"new"}
    stats = ai_client.get("/api/inbox/stats").json()
    assert stats["pending"] == 0 and stats["stalled"] == 2 and stats["analyzable"] == 2
    ai_client.fake.behaviour = "ok"
    assert not stats["running"]
    r = ai_client.post("/api/inbox/analyze").json()
    assert r["queued"] == 2
    assert ai_client.get("/api/inbox/stats").json()["running"]  # until the worker has picked it up
    assert pipeline.run_once()["suggested"] == 2
    assert not ai_client.get("/api/inbox/stats").json()["running"]
    assert ai_client.get(f"/api/items/{named}").json()["status"] == "new"  # named by hand, left alone


# --- robustness -----------------------------------------------------------------


def test_model_list_failure_is_cached_with_short_timeout(ai_client, jpeg, monkeypatch):
    import time

    import httpx

    attempts = []

    class Unreachable:
        def __init__(self, timeout=None, **kw):
            attempts.append(timeout)

        def __enter__(self):
            return self

        def __exit__(self, *exc):
            return False

        def get(self, *a, **kw):
            raise httpx.ConnectTimeout("no network in tests")

    monkeypatch.setattr(client_mod_ref.httpx, "Client", Unreachable)
    monkeypatch.setattr(client_mod_ref, "_models_cache", None)
    monkeypatch.setattr(client_mod_ref, "_models_failure", None)
    make_items(ai_client, jpeg, 1)
    # No finished jobs yet: the estimate needs the model list, which is unreachable.
    for _ in range(3):
        s = ai_client.get("/api/inbox/stats").json()
        assert s["pending"] == 1 and s["estimated_cost_usd"] is None
    assert len(attempts) == 1 and attempts[0].read == 5.0  # one short try, then the failure is remembered
    # After five minutes it tries again; a stale list is used if the retry fails.
    monkeypatch.setattr(client_mod_ref, "_models_cache", (time.time() - 7200, [{"id": "x"}]))
    monkeypatch.setattr(client_mod_ref, "_models_failure", (time.time() - 301, client_mod_ref.AiError("alt")))
    assert client_mod_ref.list_models() == [{"id": "x"}]
    assert len(attempts) == 2


def test_running_jobs_fail_after_restart(ai_client, jpeg):
    from inventa.db import SessionLocal, WriteSession
    from inventa.models import AiJob

    ids = make_items(ai_client, jpeg, 2)
    with WriteSession() as db:
        running = AiJob(mode="direct", status="running", model="m", item_ids=ids)
        batch = AiJob(mode="batch", status="in_progress", model="m:batch", item_ids=[])
        db.add_all([running, batch])
        db.commit()
        running_id, batch_id = running.id, batch.id
    assert pipeline.fail_interrupted_jobs() == 1
    with SessionLocal() as db:
        job = db.get(AiJob, running_id)
        assert job.status == "failed" and job.error == "Abgebrochen durch Neustart" and job.finished_at
        assert db.get(AiJob, batch_id).status == "in_progress"
        # The items are not stuck: they counted an attempt and are back in the queue.
        assert {e.item_id for e in pipeline.queue(db)} == set(ids)
    assert pipeline.run_once(force=True)["suggested"] == 2
