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


def test_like_wildcards_are_literal(client):
    for name in ("Box_1", "Boxx1", "50% Rabatt", "500 Schrauben"):
        client.post("/api/locations", json={"name": name})
    client.post("/api/items", json={"name": "Kabel_rot"})
    client.post("/api/items", json={"name": "Kabel blau"})

    def locs(q):
        return sorted(loc["name"] for loc in client.get("/api/search", params={"q": q}).json()["locations"])

    assert locs("x_1") == ["Box_1"]
    assert locs("50%") == ["50% Rabatt"]
    assert [i["name"] for i in client.get("/api/search", params={"q": "_"}).json()["items"]] == ["Kabel_rot"]


def _filter_fixture(client):
    keller = client.post("/api/locations", json={"name": "Keller"}).json()
    regal = client.post("/api/locations", json={"name": "Regal", "parent_id": keller["id"]}).json()
    garage = client.post("/api/locations", json={"name": "Garage"}).json()
    a = client.post("/api/items", json={"location_id": regal["id"], "name": "Kabeltrommel", "category": "Elektro"}).json()
    b = client.post("/api/items", json={"location_id": garage["id"], "name": "Kabelbinder", "category": "Werkzeug"}).json()
    c = client.post("/api/items", json={"location_id": keller["id"], "name": "Lichterkette", "category": "Deko"}).json()
    return {"keller": keller, "regal": regal, "garage": garage, "a": a, "b": b, "c": c}


def _names(client, **params):
    r = client.get("/api/search", params=params)
    assert r.status_code == 200, r.text
    return sorted(i["name"] for i in r.json()["items"])


def test_search_filters_by_category_and_area(client):
    f = _filter_fixture(client)
    assert _names(client, q="kabel") == ["Kabelbinder", "Kabeltrommel"]
    assert _names(client, q="kabel", category="Elektro") == ["Kabeltrommel"]
    assert _names(client, q="kabel", category=["Elektro", "Werkzeug"]) == ["Kabelbinder", "Kabeltrommel"]
    # area = top-level location including its whole subtree
    assert _names(client, q="kabel", area=f["keller"]["id"]) == ["Kabeltrommel"]
    assert _names(client, area=[f["keller"]["id"], f["garage"]["id"]]) == ["Kabelbinder", "Kabeltrommel", "Lichterkette"]
    assert _names(client, location_id=f["regal"]["id"]) == ["Kabeltrommel"]
    # Filters without a query list matching items; nothing at all returns nothing.
    assert _names(client, category="Deko") == ["Lichterkette"]
    assert _names(client) == []


def test_search_filters_by_status_and_age(client, data_dir):
    from datetime import timedelta

    from inventa.db import WriteSession
    from inventa.models import Item, utcnow

    f = _filter_fixture(client)
    client.patch(f"/api/items/{f['a']['id']}", json={"status": "suggested"})
    assert _names(client, q="kabel", status="open") == ["Kabeltrommel"]
    assert _names(client, q="kabel", status="confirmed") == ["Kabelbinder"]
    assert client.get("/api/search", params={"status": "maybe"}).status_code == 422

    with WriteSession() as db:
        db.get(Item, f["b"]["id"]).created_at = utcnow() - timedelta(days=20)
        db.commit()
    assert _names(client, q="kabel", since_days=7) == ["Kabeltrommel"]
    assert _names(client, q="kabel", since_days=30) == ["Kabelbinder", "Kabeltrommel"]


def test_search_scope_limits_locations(client):
    f = _filter_fixture(client)
    r = client.get("/api/search", params={"q": "regal", "area": f["garage"]["id"]}).json()
    assert r["locations"] == []
    r = client.get("/api/search", params={"q": "regal", "area": f["keller"]["id"]}).json()
    assert [loc["name"] for loc in r["locations"]] == ["Regal"]


def test_categories_endpoint(client):
    _filter_fixture(client)
    client.post("/api/items", json={"name": "Lötkolben", "category": "Elektro"})
    client.post("/api/items", json={"name": "Ohne Kategorie"})
    deleted = client.post("/api/items", json={"name": "Weg", "category": "Alt"}).json()
    client.delete(f"/api/items/{deleted['id']}")
    assert client.get("/api/categories").json() == [
        {"name": "Elektro", "count": 2}, {"name": "Deko", "count": 1}, {"name": "Werkzeug", "count": 1},
    ]
