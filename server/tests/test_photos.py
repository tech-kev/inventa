import hashlib

from fastapi.testclient import TestClient
from PIL import Image


def test_upload_creates_variants(client, jpeg, data_dir):
    item = client.post("/api/items", json={"name": ""}).json()
    r = client.post(f"/api/items/{item['id']}/photos", files={"file": ("a.jpg", jpeg(), "image/jpeg")})
    assert r.status_code == 200, r.text
    photo = r.json()
    assert (photo["width"], photo["height"]) == (1600, 1200)
    for variant, edge in (("thumb", 400), ("ai", 1024)):
        res = client.get(f"/api/photos/{photo['id']}/{variant}")
        assert res.status_code == 200
        from io import BytesIO
        assert max(Image.open(BytesIO(res.content)).size) == edge
    assert client.get(f"/api/items/{item['id']}").json()["status"] == "ai_pending"


def test_photo_requires_login(client, jpeg, app):
    item = client.post("/api/items", json={}).json()
    photo = client.post(f"/api/items/{item['id']}/photos", files={"file": ("a.jpg", jpeg(), "image/jpeg")}).json()
    assert TestClient(app).get(f"/api/photos/{photo['id']}/thumb").status_code == 401


def test_put_is_idempotent(client, jpeg):
    from inventa.models import new_id

    item = client.post("/api/items", json={}).json()
    pid = new_id()
    data = jpeg()
    r1 = client.put(f"/api/photos/{pid}", params={"item_id": item["id"]}, content=data)
    assert r1.status_code == 200, r1.text
    assert r1.json()["sha256"] == hashlib.sha256(data).hexdigest()
    r2 = client.put(f"/api/photos/{pid}", params={"item_id": item["id"]}, content=data)
    assert r2.status_code == 200 and r2.json()["seq"] == r1.json()["seq"]
    r3 = client.put(f"/api/photos/{pid}", content=jpeg(color=(0, 0, 255)))
    assert r3.status_code == 409


def test_rejects_non_images_and_oversize(client):
    item = client.post("/api/items", json={}).json()
    r = client.post(f"/api/items/{item['id']}/photos", files={"file": ("a.jpg", b"not an image", "image/jpeg")})
    assert r.status_code == 422
    client.patch("/api/admin/settings", json={"values": {"max_upload_mb": 1}})
    r = client.post(f"/api/items/{item['id']}/photos", files={"file": ("a.jpg", b"x" * (1024 * 1024 + 10), "image/jpeg")})
    assert r.status_code == 413


def test_reorder_main_photo(client, jpeg):
    item = client.post("/api/items", json={}).json()
    ids = [client.post(f"/api/items/{item['id']}/photos", files={"file": ("a.jpg", jpeg(), "image/jpeg")}).json()["id"]
           for _ in range(3)]
    client.patch(f"/api/photos/{ids[2]}", json={"position": 0})
    photos = client.get(f"/api/items/{item['id']}").json()["photos"]
    assert [p["id"] for p in photos] == [ids[2], ids[0], ids[1]]
