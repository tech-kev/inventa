from datetime import UTC, datetime, timedelta

import pytest
from fastapi.testclient import TestClient

from inventa.models import new_id
from inventa.security import base62_token


@pytest.fixture()
def device(client, app):
    """App client with a bearer token for the admin."""
    token = client.post("/api/auth/device", json={"username": "admin", "password": "correct-horse",
                                                 "device_name": "Pixel"}).json()["token"]
    return TestClient(app, headers={"Authorization": f"Bearer {token}"})


def iso(dt: datetime) -> str:
    return dt.astimezone(UTC).isoformat().replace("+00:00", "Z")


def now(offset_s: int = 0) -> str:
    return iso(datetime.now(UTC) + timedelta(seconds=offset_s))


def op(entity, id, data=None, kind="upsert", base_seq=None, at=None):
    return {"op_id": new_id(), "entity": entity, "op": kind, "id": id, "data": data or {}, "base_seq": base_seq,
            "client_updated_at": at or now()}


def pull_all(c, since=0, limit=500):
    out = []
    while True:
        r = c.get("/api/sync/pull", params={"since": since, "limit": limit}).json()
        out.extend(r["changes"])
        since = r["next_since"]
        if not r["has_more"]:
            return out, since


def test_initial_pull_contains_types_and_users(device):
    changes, cursor = pull_all(device)
    kinds = {c["entity"] for c in changes}
    assert {"location_type", "user"} <= kinds
    assert cursor == max(c["seq"] for c in changes)
    user = next(c for c in changes if c["entity"] == "user")
    assert "password_hash" not in user["data"] and "username" not in user["data"]


def test_offline_capture_roundtrip(device, jpeg):
    """Location + item + photo created offline, then pushed in one batch."""
    loc_id, item_id, photo_id = new_id(), new_id(), new_id()
    token = base62_token()
    ops = [
        op("location", loc_id, {"name": "Kiste Werkzeug", "tag_token": token}),
        op("item", item_id, {"location_id": loc_id, "user_note": "Ladegerät für Bosch 18V Akku", "quantity": 2}),
        op("photo", photo_id, {"item_id": item_id, "position": 0, "sha256": "x"}),
    ]
    res = device.post("/api/sync/push", json={"ops": ops}).json()["results"]
    assert [r["status"] for r in res] == ["applied"] * 3
    assert res[0]["data"]["number"] == 1 and res[0]["data"]["tag_token"] == token
    assert device.put(f"/api/photos/{photo_id}", content=jpeg()).status_code == 200
    changes, _ = pull_all(device)
    item = next(c for c in changes if c["entity"] == "item")["data"]
    assert item["quantity"] == 2 and item["status"] == "ai_pending"
    photo = next(c for c in changes if c["entity"] == "photo")["data"]
    assert photo["uploaded"] is True


def test_delta_pull_only_new_changes(device):
    _, cursor = pull_all(device)
    loc_id = new_id()
    device.post("/api/sync/push", json={"ops": [op("location", loc_id, {"name": "A"})]})
    changes, cursor2 = pull_all(device, since=cursor)
    assert [c["id"] for c in changes] == [loc_id]
    assert pull_all(device, since=cursor2)[0] == []


def test_pagination_does_not_skip(device):
    ops = [op("location", new_id(), {"name": f"L{i}"}) for i in range(25)]
    device.post("/api/sync/push", json={"ops": ops})
    changes, _ = pull_all(device, limit=7)
    ids = [c["id"] for c in changes if c["entity"] == "location"]
    assert sorted(ids) == sorted(o["id"] for o in ops)
    seqs = [c["seq"] for c in changes]
    assert seqs == sorted(seqs) and len(set(seqs)) == len(seqs)


def test_replay_is_idempotent(device):
    o = op("location", new_id(), {"name": "Einmal"})
    first = device.post("/api/sync/push", json={"ops": [o]}).json()["results"][0]
    again = device.post("/api/sync/push", json={"ops": [o]}).json()["results"][0]
    assert again["replayed"] is True and again["seq"] == first["seq"]
    assert len([loc for loc in device.get("/api/locations").json() if loc["name"] == "Einmal"]) == 1


def test_conflict_server_wins_when_newer(device, client):
    loc_id = new_id()
    created = device.post("/api/sync/push", json={"ops": [op("location", loc_id, {"name": "Alt"})]}).json()["results"][0]
    base = created["seq"]
    stale_time = now(-60)  # device edited a minute ago, offline
    client.patch(f"/api/locations/{loc_id}", json={"name": "Server neu"})  # web edit now
    r = device.post("/api/sync/push", json={"ops": [op("location", loc_id, {"name": "Gerät alt"}, base_seq=base,
                                                       at=stale_time)]}).json()["results"][0]
    assert r["status"] == "conflict_server_won" and r["data"]["name"] == "Server neu"
    conflicts = client.get("/api/admin/conflicts").json()
    assert conflicts[0]["winner"] == "server" and conflicts[0]["lost_data"]["name"] == "Gerät alt"


def test_conflict_client_wins_when_newer(device, client):
    item_id = new_id()
    created = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"name": "Alt"})]}).json()["results"][0]
    client.patch(f"/api/items/{item_id}", json={"name": "Server"})
    r = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"name": "Gerät", "tags": ["neu"]},
                                                       base_seq=created["seq"], at=now(2))]}).json()["results"][0]
    assert r["status"] == "conflict_client_won" and r["data"]["name"] == "Gerät" and r["data"]["tags"] == ["neu"]
    c = client.get("/api/admin/conflicts").json()[0]
    assert c["winner"] == "client" and c["lost_data"]["name"] == "Server"


def test_no_conflict_without_concurrent_change(device, client):
    item_id = new_id()
    created = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"name": "A"})]}).json()["results"][0]
    r = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"name": "B"}, base_seq=created["seq"])]})
    assert r.json()["results"][0]["status"] == "applied"
    assert client.get("/api/admin/conflicts").json() == []


def test_delete_produces_tombstone(device):
    loc_id = new_id()
    device.post("/api/sync/push", json={"ops": [op("location", loc_id, {"name": "Weg"})]})
    _, cursor = pull_all(device)
    device.post("/api/sync/push", json={"ops": [op("location", loc_id, kind="delete")]})
    changes, _ = pull_all(device, since=cursor)
    assert {"entity": "location", "id": loc_id, "deleted": True}.items() <= changes[-1].items()


def test_item_into_deleted_location_goes_to_parent(device, client):
    parent = client.post("/api/locations", json={"name": "Keller"}).json()
    box = client.post("/api/locations", json={"name": "Box", "parent_id": parent["id"]}).json()
    client.delete(f"/api/locations/{box['id']}")
    item_id = new_id()
    r = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"location_id": box["id"]})]}).json()
    assert r["results"][0]["data"]["location_id"] == parent["id"]


def test_unknown_location_rejected_without_blocking_batch(device):
    ops = [op("item", new_id(), {"location_id": new_id()}), op("location", new_id(), {"name": "OK"})]
    res = device.post("/api/sync/push", json={"ops": ops}).json()["results"]
    assert [r["status"] for r in res] == ["rejected", "applied"]


def test_cycle_via_push_keeps_server_parent(device, client):
    a = client.post("/api/locations", json={"name": "A"}).json()
    b = client.post("/api/locations", json={"name": "B", "parent_id": a["id"]}).json()
    r = device.post("/api/sync/push", json={"ops": [op("location", a["id"], {"name": "A2", "parent_id": b["id"]},
                                                       base_seq=a["seq"])]}).json()["results"][0]
    assert r["data"]["parent_id"] is None and r["data"]["name"] == "A2"


def test_client_cannot_reset_ai_status(device, client):
    item_id = new_id()
    created = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"name": "X"})]}).json()["results"][0]
    client.patch(f"/api/items/{item_id}", json={"status": "suggested"})  # e.g. AI result
    # Device, unaware, pushes its local copy (status "new") and wins the conflict.
    r = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"name": "Y", "status": "new"},
                                                       base_seq=created["seq"], at=now(5))]}).json()["results"][0]
    assert r["data"]["status"] == "suggested" and r["data"]["name"] == "Y"
    r = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"status": "confirmed"},
                                                       base_seq=r["seq"])]}).json()["results"][0]
    assert r["data"]["status"] == "confirmed"


def test_member_cannot_push_location_types(member, app, client):
    token = client.post("/api/auth/device", json={"username": "maria", "password": "maria-pass-1"}).json()["token"]
    m = TestClient(app, headers={"Authorization": f"Bearer {token}"})
    r = m.post("/api/sync/push", json={"ops": [op("location_type", new_id(), {"name": "Kiste"})]}).json()
    assert r["results"][0]["status"] == "rejected"


def test_sync_requires_auth(app, client):
    anon = TestClient(app)
    assert anon.get("/api/sync/pull").status_code == 401
    assert anon.post("/api/sync/push", json={"ops": []}).status_code == 401


def test_offline_written_nfc_uid_moves(device, client):
    a = client.post("/api/locations", json={"name": "A"}).json()
    client.post(f"/api/locations/{a['id']}/nfc", json={"uid": "04AABBCCDDEEFF"})
    b_id = new_id()
    device.post("/api/sync/push", json={"ops": [op("location", b_id, {"name": "B"})]})
    b = client.get(f"/api/locations/{b_id}").json()
    device.post("/api/sync/push", json={"ops": [op("location", b_id, {"nfc_uid": "04AABBCCDDEEFF"}, base_seq=b["seq"])]})
    assert client.get(f"/api/locations/{a['id']}").json()["nfc_uid"] is None
    assert client.get(f"/api/locations/{b_id}").json()["nfc_uid"] == "04AABBCCDDEEFF"


def test_pull_includes_nfc_password_for_locations(device, client):
    loc = client.post("/api/locations", json={"name": "Box"}).json()
    changes, _ = pull_all(device)
    data = next(c for c in changes if c["id"] == loc["id"])["data"]
    expected = client.get(f"/api/locations/{loc['id']}/nfc").json()["legacy_password_hex"]
    assert data["nfc_password_hex"] == expected and len(data["nfc_pack_hex"]) == 4


def test_item_quantity_zero_via_sync(device):
    zero, default = new_id(), new_id()
    res = device.post("/api/sync/push", json={"ops": [op("item", zero, {"name": "Aufgebraucht", "quantity": 0}),
                                                      op("item", default, {"name": "Ohne Menge"})]}).json()["results"]
    assert [r["data"]["quantity"] for r in res] == [0, 1]
