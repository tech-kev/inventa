def test_fts_finds_substrings_and_paths(client):
    keller = client.post("/api/locations", json={"name": "Keller"}).json()
    box = client.post("/api/locations", json={"name": "Elektro", "parent_id": keller["id"]}).json()
    client.post("/api/items", json={"location_id": box["id"], "name": "Akkuladegerät Bosch 18V",
                                    "tags": ["Werkzeug"], "synonyms": ["charger"]})
    client.post("/api/items", json={"name": "Weihnachtsdeko", "user_note": "Lichterkette rot"})

    def names(q):
        return [i["name"] for i in client.get("/api/search", params={"q": q}).json()["items"]]

    assert names("ladegerät") == ["Akkuladegerät Bosch 18V"]
    assert names("ladegerat") == ["Akkuladegerät Bosch 18V"]  # diacritics-insensitive
    assert names("charger") == ["Akkuladegerät Bosch 18V"]
    assert names("keller bosch") == ["Akkuladegerät Bosch 18V"]
    assert names("18") == ["Akkuladegerät Bosch 18V"]  # short term via LIKE
    assert names("lichterkette") == ["Weihnachtsdeko"]
    assert names("nichtda") == []


def test_search_follows_location_rename(client):
    loc = client.post("/api/locations", json={"name": "Dachboden"}).json()
    client.post("/api/items", json={"location_id": loc["id"], "name": "Koffer"})
    client.patch(f"/api/locations/{loc['id']}", json={"name": "Speicher"})
    r = client.get("/api/search", params={"q": "speicher"}).json()
    assert [i["name"] for i in r["items"]] == ["Koffer"]
    assert r["items"][0]["path"][0]["name"] == "Speicher"


def test_deleted_items_not_found(client):
    item = client.post("/api/items", json={"name": "Taschenlampe"}).json()
    client.delete(f"/api/items/{item['id']}")
    assert client.get("/api/search", params={"q": "taschenlampe"}).json()["items"] == []


def test_location_search_by_number(client):
    client.post("/api/locations", json={"name": "Keller"})
    r = client.get("/api/search", params={"q": "#1"}).json()
    assert r["locations"][0]["name"] == "Keller"
