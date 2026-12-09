# Inventa

Selbstgehostetes Haushalts-Inventar mit nativer Android-App. Du fotografierst Gegenstände in Kisten, Regalen und Schränken, ordnest sie per NFC-Tag oder QR-Code einem Ort zu und findest sie später über die Suche wieder. Eine KI (Vision-Modell über OpenRouter) schlägt Name, Kategorie, Tags und Synonyme vor, du bestätigst sie in der Inbox.

![Suche](screenshots/web-suche.png)

- **Foto-zentriert:** Gegenstände erkennt man am Bild, Text ist zweitrangig. Keine Pflichtfelder beim Erfassen.
- **Offline-fähige App:** Die Android-App ist ein vollständiger Spiegel der Daten, das Erfassen klappt auch im Funkloch im Keller. Abgleich läuft im Hintergrund.
- **NFC und QR:** Jeder Ort hat eine Tag-URL. Die App beschreibt NTAG213/215/216 selbst, optional mit umkehrbarem Schreibschutz. Etiketten mit QR-Code druckt die Web-UI als PDF.
- **Sparsame KI:** Mehrere Bilder pro Anfrage, verkleinerte Bildversion, Monatsbudget, optional Batch-Modus zum halben Preis.
- **Ein Container, ein Port.** Alle fachlichen Einstellungen in der Web-UI.

| Orte mit Drag & Drop | Inbox |
|---|---|
| ![Orte](screenshots/web-orte.png) | ![Inbox](screenshots/web-inbox.png) |
| **Etiketten** | **KI-Einstellungen** |
| ![Etiketten](screenshots/web-etiketten.png) | ![KI](screenshots/web-einstellungen-ki.png) |

## Installation

Voraussetzung: Docker mit Compose (z. B. über Portainer).

```bash
git clone https://github.com/tech-kev/inventa.git
cd inventa
docker compose up -d
```

`docker-compose.yml` braucht keine weiteren Angaben. Anpassen lässt sich per Umgebungsvariablen (in Portainer unter „Environment variables“):

| Variable | Standard | Bedeutung |
|---|---|---|
| `HOST_PORT` | `8080` | Port auf dem Host |
| `DATA_DIR` | `/srv/mergerfs/maindrive/AppData/Inventa` | Datenverzeichnis: Datenbank, Fotos, Backups, `secret.key` |
| `PUID` / `PGID` | `1000` / `100` | Benutzer und Gruppe, unter denen der Container läuft (Besitzer von `DATA_DIR`) |
| `TZ` | `Europe/Berlin` | Zeitzone, u. a. für die Uhrzeit des nächtlichen Backups |

Compose baut das Image bei jedem (Re-)Deploy aus dem Repo. Zusätzlich veröffentlicht die CI es unter `ghcr.io/tech-kev/inventa` (`latest`, bei Tags `vX.Y.Z` auch `X.Y.Z` und `X.Y`); wer das nutzen will, ersetzt in `docker-compose.yml` `build`/`pull_policy` durch `image: ghcr.io/tech-kev/inventa:latest`.

Der Datenordner muss dem Container-Benutzer gehören:

```bash
mkdir -p /srv/mergerfs/maindrive/AppData/Inventa
chown 1000:100 /srv/mergerfs/maindrive/AppData/Inventa
```

### Hinter Nginx Proxy Manager und Cloudflare

- **Proxy Host** auf `http://<docker-host>:8080`, SSL mit „Force SSL“. Websockets werden nicht benötigt.
- **Upload-Größe:** Unter *Advanced → Custom Nginx Configuration* `client_max_body_size 30m;` eintragen (mindestens so groß wie „Maximale Bildgröße“ in den Einstellungen, Standard 25 MB). Cloudflare erlaubt im Free-Plan bis 100 MB pro Request.
- **Weitergeleitete Header:** Inventa wertet `X-Forwarded-For/-Proto` und `CF-Connecting-IP` aus (Login-Rate-Limit, Secure-Cookie). Den Container-Port deshalb nicht direkt ins Internet freigeben, sondern nur über den Proxy erreichbar machen.
- **Nicht hinter eine Anmeldung stellen** (Cloudflare Access o. Ä.): `/.well-known/assetlinks.json` und, im Batch-Modus, `/ai-img/…` müssen ohne Login erreichbar sein. Alles andere schützt Inventa selbst.

## Erster Start

1. `http://<host>:8080` öffnen. Beim ersten Start erzeugt Inventa `secret.key` im Datenverzeichnis und zeigt den **Einrichtungsassistenten**.
2. **Administrator** anlegen.
3. **Öffentliche Basis-URL** eintragen, z. B. `https://inventa.example.org`. Sie steht in jedem NFC-Tag und QR-Code und sollte sich später nicht mehr ändern.
4. Optional den **OpenRouter-API-Key** eintragen. Er wird mit dem App-Secret verschlüsselt gespeichert und danach nur noch maskiert angezeigt (`sk-or-…abcd`).
5. Unter **Einstellungen** weitere Nutzer anlegen, Ort-Typen anpassen, KI-Modell und Budget wählen.

## Android-App

Die signierte APK hängt an jedem [Release](https://github.com/tech-kev/inventa/releases). Beim ersten Start Server-Adresse, Benutzername und Passwort eingeben. Die App bekommt ein eigenes Geräte-Token, das in den Einstellungen unter **Benutzer & Geräte** sichtbar ist und dort widerrufen werden kann.

- **Suchen:** Suchfeld, zuletzt hinzugefügte Gegenstände, zuletzt besuchte Orte, großer Scan-Button.
- **Erfassen:** Tag anhalten oder QR scannen, dann fotografieren. Nach jedem Foto optional Notiz (Diktat über die Tastatur) und Menge, „Nächster Gegenstand“. Funktioniert komplett offline.
- **Inbox:** KI-Vorschläge nach rechts wischen zum Bestätigen, Tippen zum Bearbeiten.
- **Orte:** Baum, Ortsseite mit „Gegenstände hinzufügen“, „Tag beschreiben“, „Bearbeiten“. Lange drücken zum Verschieben.
- Oben rechts zeigt die Wolke den Sync-Status (synchron, ausstehend, offline, Fehler).

Release-Builds und die nötigen GitHub-Secrets: [docs/release-secrets.md](docs/release-secrets.md).

### App Links einrichten

Damit Tag-URLs und NFC-Tags direkt die App öffnen:

1. Beim Build die Variable `APP_LINK_HOST` setzen (GitHub-Repository-Variable, siehe [docs/release-secrets.md](docs/release-secrets.md)). Android braucht den Host im Manifest.
2. SHA-256-Fingerprint des Signaturzertifikats unter **Einstellungen → Allgemein → Android App Links** eintragen. Inventa liefert daraus `/.well-known/assetlinks.json` aus.

Details und Prüfung: [docs/app-links.md](docs/app-links.md). In der App selbst werden Tags und QR-Codes immer erkannt, auch ohne App Links.

## Tags beschreiben

1. NTAG213, NTAG215 oder NTAG216 besorgen (Aufkleber oder Schlüsselanhänger, gibt es günstig im 50er-Pack).
2. In der App den Ort öffnen, **Tag beschreiben** tippen und den Tag an die Rückseite halten.
3. Gehört der Tag schon zu einem anderen Ort, fragt die App vor dem Überschreiben nach.

Standardmäßig setzt die App einen **Schreibschutz per Passwort** (Lesen bleibt für jedes Handy frei). Das Passwort leitet der Server aus dem App-Secret ab, die App kann geschützte Tags deshalb jederzeit neu beschreiben. Lock-Bits werden nie gesetzt, der Schutz ist umkehrbar. Hintergründe: [docs/nfc.md](docs/nfc.md).

Etiketten druckst du in der Web-UI unter **Etiketten**: Orte auswählen, Bogen wählen (z. B. 70 × 37 mm oder 48,5 × 25,4 mm, auch eigene Maße und angebrochene Bögen), optional 2 Etiketten pro Ort. Beim Drucken „Tatsächliche Größe“ wählen.

## KI-Erkennung

Neue Gegenstände mit Foto kommen in eine Warteschlange. Je nach Einstellung analysiert Inventa sie automatisch (nach X Minuten ohne neue Gegenstände oder ab N Stück) oder erst per Knopf in der Inbox. Die Notiz aus der App hat Vorrang vor der Bilderkennung. Kosten jeder Anfrage werden gespeichert. Ist das Monatsbudget erreicht, pausiert die Analyse sichtbar. Details: [docs/ki.md](docs/ki.md).

## Backup und Wiederherstellung

- Jede Nacht ein konsistentes SQLite-Backup nach `/data/backups` (Anzahl und Uhrzeit einstellbar).
- **Einstellungen → System → Export als ZIP**: Datenbank, alle Fotos und `secret.key`.
- Anleitung zum Wiederherstellen: [docs/backup-restore.md](docs/backup-restore.md).

## Entwicklung

```
server/   FastAPI, SQLAlchemy/Alembic, SQLite (WAL, FTS5), Hintergrund-Jobs
web/      React, Vite, TypeScript, Tailwind, shadcn/ui, TanStack Query, dnd-kit
android/  Kotlin, Jetpack Compose, Room, WorkManager, Hilt, CameraX, ML Kit
docs/     Betriebs- und Protokoll-Doku
```

```bash
# Server (Python 3.12+)
cd server
python3 -m venv .venv && .venv/bin/pip install -e '.[dev]'
INVENTA_DATA_DIR=/tmp/inventa-dev .venv/bin/uvicorn inventa.main:app --port 4810 --reload
.venv/bin/python -m pytest

# Web, Dev-Server mit Proxy auf den Server
cd web && npm install
INVENTA_BACKEND=http://127.0.0.1:4810 npm run dev
npm run build   # schreibt nach server/inventa/static

# Android
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

`INVENTA_DATA_DIR` ist nur für die Entwicklung gedacht, im Container ist der Datenpfad fest `/data`. Das Sync-Protokoll zwischen App und Server ist in [docs/sync.md](docs/sync.md) beschrieben.
