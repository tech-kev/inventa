import hashlib
import hmac
import io
import zipfile

from fastapi.testclient import TestClient


def test_tag_redirect_requires_login(client, app):
    loc = client.post("/api/locations", json={"name": "Keller"}).json()
    anon = TestClient(app, follow_redirects=False)
    r = anon.get(f"/t/{loc['tag_token']}")
    assert r.status_code == 303 and r.headers["location"] == f"/login?next=%2Ft%2F{loc['tag_token']}"
    r = client.get(f"/t/{loc['tag_token']}", follow_redirects=False)
    assert r.headers["location"] == f"/orte/{loc['id']}"
    r = client.get("/t/doesnotexist", follow_redirects=False)
    assert r.headers["location"].startswith("/orte?tag=unbekannt")


def test_assetlinks(client, app):
    anon = TestClient(app)
    assert anon.get("/.well-known/assetlinks.json").json() == []
    fp = "AB" * 32
    client.patch("/api/admin/settings", json={"values": {"app_cert_fingerprints": [fp]}})
    data = anon.get("/.well-known/assetlinks.json").json()
    assert data[0]["target"]["package_name"] == "de.techkev.inventa"
    assert data[0]["target"]["sha256_cert_fingerprints"][0].replace(":", "") == fp


def test_nfc_password_derivation(client, data_dir):
    loc = client.post("/api/locations", json={"name": "Box"}).json()
    info = client.get(f"/api/locations/{loc['id']}/nfc").json()
    secret = bytes.fromhex((data_dir / "secret.key").read_text().strip())
    legacy = hmac.new(secret, loc["tag_token"].encode(), hashlib.sha256).digest()[:4].hex().upper()
    assert info["legacy_password_hex"] == legacy
    assert len(info["pack_hex"]) == 4
    assert info["url"] == f"https://inventa.example.org/t/{loc['tag_token']}"
    # Legacy password via token (tags protected before the server-wide password).
    assert client.get("/api/nfc/password", params={"token": loc["tag_token"]}).json()["password_hex"] == legacy


def test_nfc_password_is_server_wide(client):
    a = client.post("/api/locations", json={"name": "A"}).json()
    b = client.post("/api/locations", json={"name": "B"}).json()
    pwd = client.get(f"/api/locations/{a['id']}/nfc").json()["password_hex"]
    assert len(pwd) == 8
    assert client.get(f"/api/locations/{b['id']}/nfc").json()["password_hex"] == pwd
    me = client.get("/api/auth/me").json()
    assert me["nfc_password_hex"] == pwd and len(me["nfc_pack_hex"]) == 4
    assert client.get("/api/admin/settings").json()["nfc_password_hex"] == pwd


def test_nfc_password_requires_auth(client, app):
    loc = client.post("/api/locations", json={"name": "Box"}).json()
    anon = TestClient(app)
    assert anon.get(f"/api/locations/{loc['id']}/nfc").status_code == 401
    assert anon.get("/api/nfc/password", params={"token": loc["tag_token"]}).status_code == 401


def test_nfc_uid_moves_between_locations(client):
    a = client.post("/api/locations", json={"name": "A"}).json()
    b = client.post("/api/locations", json={"name": "B"}).json()
    client.post(f"/api/locations/{a['id']}/nfc", json={"uid": "04a1b2c3d4e5f6"})
    assert client.get("/api/nfc/uid/04A1B2C3D4E5F6").json()["id"] == a["id"]
    r = client.post(f"/api/locations/{b['id']}/nfc", json={"uid": "04:A1:B2:C3:D4:E5:F6"}).json()
    assert r["previous_location_id"] == a["id"]
    assert client.get(f"/api/locations/{a['id']}").json()["nfc_uid"] is None
    assert client.post(f"/api/locations/{b['id']}/nfc", json={"uid": "zzzzzzzzzz"}).status_code == 422


def test_labels_pdf(client):
    ids = [client.post("/api/locations", json={"name": f"Kiste {i} mit langem Namen für Umbruch"}).json()["id"]
           for i in range(5)]
    r = client.post("/api/labels/pdf", json={"location_ids": ids, "template": "a4_48_5x25_4"})
    assert r.status_code == 200 and r.content.startswith(b"%PDF")
    # 3x8 = 24 per sheet; start at 22 with 2 copies -> 10 labels spill onto page 2.
    r2 = client.post("/api/labels/pdf", json={"location_ids": ids, "template": "a4_70x37", "start_position": 22,
                                              "copies": 2})
    assert r2.content.count(b"/Type /Page") - r2.content.count(b"/Type /Pages") == 2


def test_labels_custom_layout_validation(client):
    loc = client.post("/api/locations", json={"name": "X"}).json()
    bad = {"page_w": 210, "page_h": 297, "label_w": 100, "label_h": 30, "cols": 3, "rows": 2, "margin_left": 0,
           "margin_top": 0, "gap_x": 0, "gap_y": 0}
    r = client.post("/api/labels/pdf", json={"location_ids": [loc["id"]], "template": "custom", "custom": bad})
    assert r.status_code == 422
    good = {**bad, "cols": 2}
    r = client.post("/api/labels/pdf", json={"location_ids": [loc["id"]], "template": "custom", "custom": good})
    assert r.status_code == 200


def test_backup_create_list_prune(client, data_dir):
    from inventa.services import backup

    client.post("/api/locations", json={"name": "Keller"})
    r = client.post("/api/admin/backups")
    assert r.status_code == 200
    names = [b["name"] for b in client.get("/api/admin/backups").json()]
    assert names == [r.json()["name"]]
    import sqlite3

    con = sqlite3.connect(data_dir / "backups" / names[0])
    assert con.execute("SELECT name FROM locations").fetchall() == [("Keller",)]
    con.close()
    # fake older backups, then prune
    for i in range(3):
        (data_dir / "backups" / f"inventa-2020010{i + 1}-000000.db").write_bytes(b"x")
    assert backup.prune(2) == 2
    assert len(backup.list_backups()) == 2


def test_backup_admin_only(member):
    assert member.get("/api/admin/backups").status_code == 403
    assert member.get("/api/admin/backups/export").status_code == 403


def test_export_zip(client, jpeg):
    item = client.post("/api/items", json={"name": "Hammer"}).json()
    client.post(f"/api/items/{item['id']}/photos", files={"file": ("a.jpg", jpeg(), "image/jpeg")})
    r = client.get("/api/admin/backups/export")
    z = zipfile.ZipFile(io.BytesIO(r.content))
    names = z.namelist()
    assert "inventa.db" in names and "secret.key" in names
    assert sum(1 for n in names if n.startswith("photos/")) == 3


def test_backup_name_traversal(client):
    assert client.get("/api/admin/backups/..%2Fsecret.key").status_code == 404
