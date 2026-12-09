def test_member_cannot_use_admin_api(member):
    assert member.get("/api/admin/settings").status_code == 403
    assert member.get("/api/admin/users").status_code == 403
    assert member.post("/api/location-types", json={"name": "Kiste"}).status_code == 403


def test_member_can_manage_inventory(member):
    r = member.post("/api/locations", json={"name": "Keller"})
    assert r.status_code == 200
    r = member.post("/api/items", json={"location_id": r.json()["id"], "name": "Hammer"})
    assert r.status_code == 200


def test_nothing_visible_without_login(client, app):
    from fastapi.testclient import TestClient

    loc = client.post("/api/locations", json={"name": "Keller"}).json()
    anon = TestClient(app)
    for url in ["/api/locations", f"/api/locations/{loc['id']}", "/api/items", "/api/search?q=kel",
                "/api/recent", "/api/location-types"]:
        assert anon.get(url).status_code == 401, url


def test_settings_never_return_api_key(client):
    r = client.patch("/api/admin/settings", json={"openrouter_api_key": "sk-or-v1-secretsecretsecret1234"})
    assert r.status_code == 200
    body = r.text
    assert "secretsecret" not in body
    assert r.json()["openrouter_api_key_masked"] == "sk-or-…1234"
    assert "secretsecret" not in client.get("/api/admin/settings").text


def test_api_key_encrypted_at_rest(client, data_dir):
    import sqlite3

    client.patch("/api/admin/settings", json={"openrouter_api_key": "sk-or-v1-plaintextcheck9999"})
    con = sqlite3.connect(data_dir / "inventa.db")
    rows = con.execute("SELECT value FROM settings WHERE key='openrouter_api_key'").fetchall()
    assert rows and "plaintextcheck" not in rows[0][0]


def test_settings_validation(client):
    assert client.patch("/api/admin/settings", json={"values": {"ai_image_quality": 500}}).status_code == 422
    assert client.patch("/api/admin/settings", json={"values": {"unknown": 1}}).status_code == 422
    r = client.patch("/api/admin/settings", json={"values": {"app_cert_fingerprints": ["ab" * 32]}})
    assert r.json()["app_cert_fingerprints"][0].startswith("AB:AB:")
