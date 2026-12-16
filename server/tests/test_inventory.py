def make_loc(c, name, parent=None, **kw):
    r = c.post("/api/locations", json={"name": name, "parent_id": parent, **kw})
    assert r.status_code == 200, r.text
    return r.json()


def test_location_numbers_are_sequential(client):
    a = make_loc(client, "Keller")
    b = make_loc(client, "Regal 1", a["id"])
    assert (a["number"], b["number"]) == (1, 2)
    assert b["number_label"] == "#002"
    assert len(a["tag_token"]) == 22


def test_quantity_zero_is_kept_on_create(client):
    assert client.post("/api/items", json={"name": "Leer", "quantity": 0}).json()["quantity"] == 0
    assert client.post("/api/items", json={"name": "Standard"}).json()["quantity"] == 1


def test_cycle_prevention(client):
    a = make_loc(client, "A")
    b = make_loc(client, "B", a["id"])
    c = make_loc(client, "C", b["id"])
    assert client.patch(f"/api/locations/{a['id']}", json={"parent_id": c["id"]}).status_code == 409
    assert client.patch(f"/api/locations/{a['id']}", json={"parent_id": a["id"]}).status_code == 409
    assert client.post("/api/move", json={"location_ids": [a["id"]], "target_id": b["id"]}).status_code == 409


def test_location_detail_and_path(client):
    keller = make_loc(client, "Keller")
    regal = make_loc(client, "Regal 2", keller["id"])
    box = make_loc(client, "Elektro", regal["id"])
    client.post("/api/items", json={"location_id": box["id"], "name": "Kabeltrommel"})
    d = client.get(f"/api/locations/{box['id']}").json()
    assert [p["name"] for p in d["path"]] == ["Keller", "Regal 2", "Elektro"]
    assert d["items"][0]["name"] == "Kabeltrommel"
    assert d["item_count"] == 1


def test_delete_location_moves_contents_up(client):
    keller = make_loc(client, "Keller")
    box = make_loc(client, "Box", keller["id"])
    sub = make_loc(client, "Tüte", box["id"])
    item = client.post("/api/items", json={"location_id": box["id"], "name": "Schraube"}).json()
    assert client.delete(f"/api/locations/{box['id']}").status_code == 200
    assert client.get(f"/api/items/{item['id']}").json()["location_id"] == keller["id"]
    assert client.get(f"/api/locations/{sub['id']}").json()["parent_id"] == keller["id"]
    assert client.get(f"/api/locations/{box['id']}").status_code == 404


def test_move_returns_previous_for_undo(client):
    a = make_loc(client, "A")
    b = make_loc(client, "B")
    item = client.post("/api/items", json={"location_id": a["id"], "name": "X"}).json()
    r = client.post("/api/move", json={"item_ids": [item["id"]], "target_id": b["id"]}).json()
    assert r["previous"]["items"][item["id"]] == a["id"]
    hist = client.get(f"/api/items/{item['id']}/history").json()
    assert hist[0]["action"] == "moved"


def test_item_tags_and_update(client):
    item = client.post("/api/items", json={"name": "Bohrer", "tags": ["Werkzeug", "werkzeug", "Bosch"]}).json()
    assert item["tags"] == ["Bosch", "Werkzeug"]
    r = client.patch(f"/api/items/{item['id']}", json={"tags": ["Akku"], "quantity": 3, "status": "confirmed"})
    assert r.json()["tags"] == ["Akku"] and r.json()["quantity"] == 3 and r.json()["status"] == "confirmed"


def test_client_supplied_ids(client):
    from inventa.models import new_id

    lid = new_id()
    r = client.post("/api/locations", json={"id": lid, "name": "Box"})
    assert r.json()["id"] == lid
    assert client.post("/api/locations", json={"id": lid, "name": "Box"}).status_code == 409


def test_activity_log(client):
    make_loc(client, "Keller")
    log = client.get("/api/admin/activity").json()
    assert log[0]["action"] == "created" and "Keller" in log[0]["summary"]
