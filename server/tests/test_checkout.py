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
    assert out["checked_out_by_name"] == "Admin"
    # Taken out = no longer in the box, but it remembers where it was.
    assert out["location_id"] is None and out["previous_location_id"] == box["id"]
    assert out["path"] == [] and out["previous_path"][0]["name"] == "Werkzeugkiste"
    listed = client.get("/api/items", params={"checked_out": True}).json()
    assert [i["id"] for i in listed] == [item["id"]]
    assert client.get("/api/items", params={"location_id": box["id"]}).json() == []
    assert client.get("/api/counts").json() == {"inbox": 0, "unplaced": 0, "checked_out": 1}

    back = client.post(f"/api/items/{item['id']}/checkin", json={}).json()
    assert back["checked_out_at"] is None and back["checkout_reason"] == "" and back["location_id"] == box["id"]
    assert back["previous_location_id"] is None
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
    # The app clears location_id itself; the server must still remember the box.
    r = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"checked_out_at": now(), "checkout_reason": "Baustelle",
                                                                         "location_id": None}, base_seq=seq)]}).json()["results"][0]
    assert r["status"] == "applied" and r["data"]["checkout_reason"] == "Baustelle" and r["data"]["checked_out_at"]
    assert r["data"]["location_id"] is None and r["data"]["previous_location_id"] == loc["id"]
    other = make_loc(client, "Schrank")
    r = device.post("/api/sync/push", json={"ops": [op("item", item_id, {"checked_out_at": None, "checkout_reason": "",
                                                                         "location_id": other["id"]}, base_seq=r["seq"])]})
    data = r.json()["results"][0]["data"]
    assert data["checked_out_at"] is None and data["location_id"] == other["id"]
    actions = [h["action"] for h in client.get(f"/api/items/{item_id}/history").json()]
    assert "checked_out" in actions and "checked_in" in actions


def test_checkin_via_sync_without_location_goes_back(device, client):  # noqa: F811
    loc = make_loc(client, "Kabelbox")
    item = client.post("/api/items", json={"location_id": loc["id"], "name": "Zollstock"}).json()
    out = client.post(f"/api/items/{item['id']}/checkout", json={"reason": "In Benutzung"}).json()
    r = device.post("/api/sync/push", json={"ops": [op("item", item["id"], {"checked_out_at": None, "checkout_reason": "",
                                                                             "location_id": None}, base_seq=out["seq"])]})
    data = r.json()["results"][0]["data"]
    assert data["checked_out_at"] is None and data["location_id"] == loc["id"] and data["previous_location_id"] is None


def test_moving_a_taken_out_item_puts_it_back(client):
    a = make_loc(client, "A")
    b = make_loc(client, "B")
    item = client.post("/api/items", json={"location_id": a["id"], "name": "Hammer"}).json()
    client.post(f"/api/items/{item['id']}/checkout", json={})
    client.post("/api/move", json={"item_ids": [item["id"]], "location_ids": [], "target_id": b["id"]})
    moved = client.get(f"/api/items/{item['id']}").json()
    assert moved["checked_out_at"] is None and moved["location_id"] == b["id"] and moved["previous_location_id"] is None


def test_deleted_previous_location_falls_back_to_parent(client):
    shelf = make_loc(client, "Regal")
    box = client.post("/api/locations", json={"name": "Box", "parent_id": shelf["id"]}).json()
    item = client.post("/api/items", json={"location_id": box["id"], "name": "Kabel"}).json()
    client.post(f"/api/items/{item['id']}/checkout", json={})
    assert client.delete(f"/api/locations/{box['id']}").status_code == 200
    assert client.get(f"/api/items/{item['id']}").json()["previous_location_id"] == shelf["id"]
    assert client.post(f"/api/items/{item['id']}/checkin", json={}).json()["location_id"] == shelf["id"]


def test_offline_edit_of_taken_out_item_keeps_it_out(device, client):  # noqa: F811
    loc = make_loc(client, "Werkbank")
    item = client.post("/api/items", json={"location_id": loc["id"], "name": "Säge"}).json()
    out = client.post(f"/api/items/{item['id']}/checkout", json={"reason": "Garten"}).json()
    # Plain edit from the app: location_id (still the old place) comes along, no checkout fields.
    r = device.post("/api/sync/push", json={"ops": [op("item", item["id"], {"name": "Fuchsschwanz", "location_id": loc["id"]},
                                                       base_seq=out["seq"])]}).json()["results"][0]
    data = r["data"]
    assert r["status"] == "applied" and data["name"] == "Fuchsschwanz"
    assert data["checked_out_at"] and data["checkout_reason"] == "Garten"
    assert data["location_id"] is None and data["previous_location_id"] == loc["id"]


def test_offline_create_and_checkout_keeps_previous_location(device, client):  # noqa: F811
    loc = make_loc(client, "Regal")
    item_id = str(uuid.uuid4())
    # Create and checkout merged in one op by the app: no location, but where it was taken from.
    r = device.post("/api/sync/push", json={"ops": [op("item", item_id, {
        "name": "Leiter", "location_id": None, "checked_out_at": now(), "checkout_reason": "Nachbar",
        "previous_location_id": loc["id"]})]}).json()["results"][0]
    data = r["data"]
    assert r["status"] == "applied" and data["checked_out_at"] and data["checkout_reason"] == "Nachbar"
    assert data["location_id"] is None and data["previous_location_id"] == loc["id"]
    assert client.post(f"/api/items/{item_id}/checkin", json={}).json()["location_id"] == loc["id"]
    # A place unknown to the server only loses the place, not the item.
    r = device.post("/api/sync/push", json={"ops": [op("item", str(uuid.uuid4()), {
        "name": "Eimer", "location_id": None, "checked_out_at": now(),
        "previous_location_id": str(uuid.uuid4())})]}).json()["results"][0]
    assert r["status"] == "applied" and r["data"]["checked_out_at"] and r["data"]["previous_location_id"] is None
