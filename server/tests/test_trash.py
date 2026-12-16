"""Trash: restore and final deletion of items and locations."""

from datetime import timedelta

from tests.test_inventory import make_loc
from tests.test_sync import device, now, op, pull_all  # noqa: F401 - fixture


def test_deleted_item_goes_to_trash_and_comes_back(client, jpeg):
    box = make_loc(client, "Werkzeugkiste")
    item = client.post("/api/items", json={"location_id": box["id"], "name": "Zange"}).json()
    photo = client.post(f"/api/items/{item['id']}/photos", files={"file": ("a.jpg", jpeg(), "image/jpeg")}).json()
    assert client.delete(f"/api/items/{item['id']}").status_code == 200

    t = client.get("/api/trash").json()
    assert t["retention_days"] == 30
    [entry] = t["items"]
    assert entry["id"] == item["id"] and entry["name"] == "Zange" and entry["photo_id"] == photo["id"]
    assert entry["location"].endswith("Werkzeugkiste") and entry["deleted_by_name"] == "Admin"
    assert entry["purge_at"] > entry["deleted_at"]
    # The photo of a trashed item can still be shown.
    assert client.get(f"/api/photos/{photo['id']}/thumb").status_code == 200

    assert client.post(f"/api/trash/items/{item['id']}/restore").status_code == 200
    back = client.get(f"/api/items/{item['id']}").json()
    assert back["location_id"] == box["id"] and [p["id"] for p in back["photos"]] == [photo["id"]]
    assert client.get("/api/trash").json()["items"] == []
    assert client.get(f"/api/items/{item['id']}/history").json()[0]["action"] == "restored"
    assert client.post(f"/api/trash/items/{item['id']}/restore").status_code == 404


def test_restore_item_whose_location_is_gone(client):
    room = make_loc(client, "Keller")
    box = make_loc(client, "Box", room["id"])
    item = client.post("/api/items", json={"location_id": box["id"], "name": "Kabel"}).json()
    client.delete(f"/api/items/{item['id']}")
    client.delete(f"/api/locations/{box['id']}")
    client.post(f"/api/trash/items/{item['id']}/restore")
    # Lands in the nearest location that still exists.
    assert client.get(f"/api/items/{item['id']}").json()["location_id"] == room["id"]


def test_restored_location_gets_its_contents_back(client):
    room = make_loc(client, "Keller")
    shelf = make_loc(client, "Regal", room["id"])
    sub = make_loc(client, "Fach", shelf["id"])
    item = client.post("/api/items", json={"location_id": shelf["id"], "name": "Kiste"}).json()
    moved_later = client.post("/api/items", json={"location_id": shelf["id"], "name": "Lampe"}).json()
    client.delete(f"/api/locations/{shelf['id']}")
    assert client.get(f"/api/items/{item['id']}").json()["location_id"] == room["id"]
    other = make_loc(client, "Garage")
    client.patch(f"/api/items/{moved_later['id']}", json={"location_id": other["id"]})

    [entry] = client.get("/api/trash").json()["locations"]
    assert entry["id"] == shelf["id"] and entry["parent"] == "#001 Keller"
    assert client.post(f"/api/trash/locations/{shelf['id']}/restore").status_code == 200
    detail = client.get(f"/api/locations/{shelf['id']}").json()
    assert detail["parent_id"] == room["id"]
    assert [c["id"] for c in detail["children"]] == [sub["id"]]
    assert [i["id"] for i in detail["items"]] == [item["id"]]
    # Moved somewhere else in the meantime: stays there.
    assert client.get(f"/api/items/{moved_later['id']}").json()["location_id"] == other["id"]


def test_purge_single_and_empty(client, jpeg, data_dir):
    box = make_loc(client, "Box")
    a = client.post("/api/items", json={"location_id": box["id"], "name": "A"}).json()
    b = client.post("/api/items", json={"location_id": box["id"], "name": "B", "tags": ["x"]}).json()
    client.post(f"/api/items/{a['id']}/photos", files={"file": ("a.jpg", jpeg(), "image/jpeg")})
    files_before = sum(1 for p in (data_dir / "photos").rglob("*") if p.is_file())
    assert files_before > 0
    client.delete(f"/api/items/{a['id']}")
    client.delete(f"/api/items/{b['id']}")
    # b was deleted while in the box; purging the box keeps b restorable at the top level.
    client.delete(f"/api/locations/{box['id']}")

    assert client.delete(f"/api/trash/items/{a['id']}").status_code == 200
    assert not any(p.is_file() for p in (data_dir / "photos").rglob("*"))
    assert client.get(f"/api/items/{a['id']}").status_code == 404
    assert client.delete(f"/api/trash/locations/{box['id']}").status_code == 200
    client.post(f"/api/trash/items/{b['id']}/restore")
    assert client.get(f"/api/items/{b['id']}").json()["location_id"] is None

    client.delete(f"/api/items/{b['id']}")
    assert client.delete("/api/trash").json()["purged"] == 1
    t = client.get("/api/trash").json()
    assert t["items"] == [] and t["locations"] == []


def test_expired_entries_are_purged(client, app):
    from inventa.db import WriteSession
    from inventa.models import Item, utcnow
    from inventa.services import trash

    old = client.post("/api/items", json={"name": "Alt"}).json()
    fresh = client.post("/api/items", json={"name": "Neu"}).json()
    client.delete(f"/api/items/{old['id']}")
    client.delete(f"/api/items/{fresh['id']}")
    r = client.patch("/api/admin/settings", json={"values": {"trash_days": 7}})
    assert r.status_code == 200 and r.json()["trash_days"] == 7
    assert client.patch("/api/admin/settings", json={"values": {"trash_days": 0}}).status_code == 422
    with WriteSession() as db:
        db.get(Item, old["id"]).deleted_at = utcnow() - timedelta(days=8)
        db.commit()
        assert trash.purge_expired(db) == 1
        db.commit()
    assert [i["id"] for i in client.get("/api/trash").json()["items"]] == [fresh["id"]]


def test_member_can_use_trash(client, member):
    item = member.post("/api/items", json={"name": "Teil"}).json()
    member.delete(f"/api/items/{item['id']}")
    assert [i["id"] for i in member.get("/api/trash").json()["items"]] == [item["id"]]
    assert member.post(f"/api/trash/items/{item['id']}/restore").status_code == 200


def test_restore_reaches_the_app(client, device):  # noqa: F811
    item = client.post("/api/items", json={"name": "Schere"}).json()
    client.delete(f"/api/items/{item['id']}")
    _, since = pull_all(device)
    client.post(f"/api/trash/items/{item['id']}/restore")
    changes = [c for c in pull_all(device, since)[0] if c["id"] == item["id"]]
    assert changes and not changes[-1]["deleted"] and changes[-1]["data"]["name"] == "Schere"


def test_sync_upsert_restores_trashed_item_with_photos(client, device, jpeg):  # noqa: F811
    box = make_loc(client, "Werkzeugkiste")
    item = client.post("/api/items", json={"location_id": box["id"], "name": "Zange"}).json()
    photo = client.post(f"/api/items/{item['id']}/photos", files={"file": ("a.jpg", jpeg(), "image/jpeg")}).json()
    seq = client.get(f"/api/items/{item['id']}").json()["seq"]
    client.delete(f"/api/items/{item['id']}")
    # The app, unaware of the delete, edited the item offline afterwards.
    r = device.post("/api/sync/push", json={"ops": [op("item", item["id"], {"name": "Kombizange", "location_id": box["id"]},
                                                       base_seq=seq, at=now(5))]}).json()["results"][0]
    assert r["status"] == "conflict_client_won" and r["data"]["name"] == "Kombizange"
    back = client.get(f"/api/items/{item['id']}").json()
    assert back["location_id"] == box["id"] and [p["id"] for p in back["photos"]] == [photo["id"]]
    assert client.get("/api/trash").json()["items"] == []
    assert client.get(f"/api/photos/{photo['id']}/thumb").status_code == 200
    assert "restored" in [h["action"] for h in client.get(f"/api/items/{item['id']}/history").json()]


def test_sync_upsert_restores_trashed_location_with_contents(client, device):  # noqa: F811
    room = make_loc(client, "Keller")
    shelf = make_loc(client, "Regal", room["id"])
    item = client.post("/api/items", json={"location_id": shelf["id"], "name": "Kiste"}).json()
    seq = client.get(f"/api/locations/{shelf['id']}").json()["seq"]
    client.delete(f"/api/locations/{shelf['id']}")
    r = device.post("/api/sync/push", json={"ops": [op("location", shelf["id"], {"name": "Regal links"},
                                                       base_seq=seq, at=now(5))]}).json()["results"][0]
    assert r["status"] == "conflict_client_won" and r["data"]["name"] == "Regal links"
    detail = client.get(f"/api/locations/{shelf['id']}").json()
    assert detail["parent_id"] == room["id"] and [i["id"] for i in detail["items"]] == [item["id"]]
    assert client.get("/api/trash").json()["locations"] == []


def test_location_numbers_are_not_reused_after_purge(client):
    from sqlalchemy import text

    from inventa.db import WriteSession

    make_loc(client, "A")
    b = make_loc(client, "B")
    assert b["number"] == 2
    client.delete(f"/api/locations/{b['id']}")
    assert client.delete(f"/api/trash/locations/{b['id']}").status_code == 200
    # The label "#002" may still be stuck somewhere: the next location gets a new number.
    assert make_loc(client, "C")["number"] == 3
    # A counter behind the numbers in use (e.g. an older backup restored) never hands out a taken one.
    with WriteSession() as db:
        db.execute(text("UPDATE sync_state SET last_location_number = 0"))
        db.commit()
    assert make_loc(client, "D")["number"] == 4
