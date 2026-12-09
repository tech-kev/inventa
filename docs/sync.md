# Sync-Protokoll

Die App ist ein vollständiger Offline-Spiegel. Sie gleicht sich über zwei Endpunkte mit dem Server ab. Authentifizierung per Geräte-Token (`Authorization: Bearer inv_…`).

## IDs und Versionen

- Alle IDs sind UUIDv7 und werden vom Client erzeugt. Die Ortsnummer (`number`) vergibt der Server beim ersten Push.
- Der `tag_token` eines offline angelegten Orts entsteht auf dem Client (128 Bit, base62, 22 Zeichen). Der Server übernimmt ihn. So kann ein NFC-Tag schon vor dem ersten Sync beschrieben werden.
- Jede Änderung an einem synchronisierten Datensatz bekommt eine neue globale Sequenznummer `seq`. Sie ist gleichzeitig die Version des Datensatzes.

## Pull

```
GET /api/sync/pull?since=<seq>&limit=500
```

```json
{
  "changes": [
    {"entity": "location", "id": "…", "seq": 812, "deleted": false, "data": {…}},
    {"entity": "item", "id": "…", "seq": 813, "deleted": true}
  ],
  "next_since": 813,
  "has_more": false,
  "server_seq": 813,
  "server_time": "2026-12-09T19:00:00Z"
}
```

Entitäten: `user` (nur id und Anzeigename), `location_type`, `location`, `item` (inkl. `tags` und `synonyms`), `photo` (nur Metadaten), `ai_suggestion`. Gelöschte Datensätze kommen als Tombstone (`deleted: true`). Der Client ruft so lange mit `since = next_since` ab, bis `has_more` false ist.

## Push

```
POST /api/sync/push
{"ops": [
  {"op_id": "<uuid>", "entity": "item", "op": "upsert", "id": "<uuid>",
   "data": {"name": "…", "location_id": "…"}, "base_seq": 805,
   "client_updated_at": "2026-12-09T18:59:12Z"}
]}
```

- `op`: `upsert` oder `delete`. Bei neuen Datensätzen ist `base_seq` `null`.
- `data` enthält nur die Felder, die der Client setzen darf:
  - `location`: name, type_id, parent_id, note, photo_id, nfc_uid, beim Anlegen zusätzlich tag_token
  - `item`: location_id, name, description, category, quantity, user_note, tags, synonyms, status (nur `confirmed`)
  - `photo`: item_id oder location_id, position, sha256
  - `location_type`: nur für Admins
- Der Server wendet die Ops in Reihenfolge an. Jede Op wird einzeln gespeichert, eine abgelehnte Op blockiert die übrigen nicht.
- Antwort pro Op: `applied`, `conflict_client_won`, `conflict_server_won` oder `rejected` (mit `error`), dazu der aktuelle Serverstand (`seq`, `data`).
- Wiederholte Ops mit derselben `op_id` werden nicht erneut angewendet (`replayed: true`).
- Der Client hält pro Datensatz höchstens eine ausstehende Op (die jeweils neueste Fassung) und aktualisiert `base_seq` nach jeder Antwort.

## Konflikte

Hat sich der Datensatz auf dem Server seit `base_seq` geändert, gewinnt die spätere Änderung (`client_updated_at` gegen `updated_at` auf dem Server, Zeiten in der Zukunft werden auf Serverzeit + 5 min begrenzt). Die verlorene Fassung landet im Konflikt-Log (Web-UI: Einstellungen → System).

Sonderfälle:
- Der Status eines Gegenstands gehört dem Server (KI-Pipeline). Ein Client kann ihn nur auf `confirmed` setzen.
- Liegt der Zielort inzwischen gelöscht vor, landet der Gegenstand im nächsten nicht gelöschten Elternort.
- Würde eine Verschiebung einen Zyklus erzeugen, behält der Server den alten Elternort und übernimmt die übrigen Felder.

## Fotos

1. Metadaten per Push (`photo`-Upsert).
2. Datei per `PUT /api/photos/{id}` (Body = Bilddaten). Idempotent: dieselben Bytes nochmal sind ein No-Op, andere Bytes für ein bereits hochgeladenes Foto ergeben 409.
3. Download: `GET /api/photos/{id}/thumb` und `/original`. Thumbnails zuerst, Originale im Hintergrund (optional nur im WLAN).
