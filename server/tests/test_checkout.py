"""Taking items out ("Entnehmen"), putting them back, items without location."""

import uuid

from tests.test_inventory import make_loc
from tests.test_sync import device, now, op  # noqa: F401 - fixture


def test_checkout_and_checkin_to_old_location(client):
    box = make_loc(client, "Werkzeugkiste")
    item = client.post("/api/items", json={"location_id": box["id"], "name": "Akkuschrauber"}).json()
    r = client.post(f"/api/items/{item['id']}/checkout", json={"reason": "  Ausgeliehen  an Nachbar "})
    assert r.status_code == 200
    out = r.json()
    assert out["checked_out_at"] and out["checkout_reason"] == "Ausgeliehen an Nachbar"
    assert out["checked_out_by_name"] == "Admin" and out["location_id"] == box["id"]
    listed = client.get("/api/items", params={"checked_out": True}).json()
    assert [i["id"] for i in listed] == [item["id"]]
    assert listed[0]["path"][0]["name"] == "Werkzeugkiste"
    assert client.get("/api/counts").json() == {"inbox": 0, "unplaced": 0, "checked_out": 1}

    back = client.post(f"/api/items/{item['id']}/checkin", json={}).json()
    assert back["checked_out_at"] is None and back["checkout_reason"] == "" and back["location_id"] == box["id"]
    assert client.get("/api/items", params={"checked_out": True}).json() == []
    actions = [h["action"] for h in client.get(f"/api/items/{item['id']}/history").json()]
    assert actions[:2] == ["checked_in", "checked_out"]


def test_checkin_into_other_location_or_none(client):
    a = make_loc(client, "A")
    b = make_loc(client, "B")
    item = client.post("/api/items", json={"location_id": a["id"], "name": "Zange"}).json()
    client.post(f"/api/items/{item['id']}/checkout", json={"reason": ""})
    assert client.post(f"/api/items/{item['id']}/checkin", json={"location_id": b["id"]}).json()["location_id"] == b["id"]
    client.post(f"/api/items/{item['id']}/checkout", json={})
    assert client.post(f"/api/items/{item['id']}/checkin", json={"location_id": None}).json()["location_id"] is None
    assert client.post(f"/api/items/{item['id']}/checkin", json={"location_id": "nope"}).status_code == 404


def test_unplaced_lists_items_without_location_but_not_taken_out(client):
    loc = make_loc(client, "Keller")
    placed = client.post("/api/items", json={"location_id": loc["id"], "name": "Placed"}).json()
    loose = client.post("/api/items", json={"name": "Loose"}).json()
    out = client.post("/api/items", json={"name": "Loose out"}).json()
    client.post(f"/api/items/{out['id']}/checkout", json={"reason": "Reparatur"})
    ids = [i["id"] for i in client.get("/api/items", params={"unplaced": True}).json()]
    assert ids == [loose["id"]]
    assert placed["id"] not in ids
    assert client.get("/api/counts").json()["unplaced"] == 1


def test_checkout_via_sync_roundtrip(device, client):  # noqa: F811
    loc = make_loc(client, "Regal")
    item_id = str(uuid.uuid4())
    created = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"name": "Bohrer", "location_id": loc["id"]})]})
    seq = created.json()["results"][0]["seq"]
    r = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"checked_out_at": now(), "checkout_reason": "Baustelle"},
                                                       base_seq=seq)]}).json()["results"][0]
    assert r["status"] == "applied" and r["data"]["checkout_reason"] == "Baustelle" and r["data"]["checked_out_at"]
    other = make_loc(client, "Schrank")
    r = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"checked_out_at": None, "checkout_reason": "",
                                                                         "location_id": other["id"]}, base_seq=r["seq"])]})
    data = r.json()["results"][0]["data"]
    assert data["checked_out_at"] is None and data["location_id"] == other["id"]
    actions = [h["action"] for h in client.get(f"/api/items/{item_id}/history").json()]
    assert "checked_out" in actions and "checked_in" in actions
