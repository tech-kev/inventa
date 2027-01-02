# Inventa

Selbstgehostetes Haushalts-Inventar mit nativer Android-App. Du fotografierst Gegenstände in Kisten, Regalen und Schränken, ordnest sie per NFC-Tag oder QR-Code einem Ort zu und findest sie später über die Suche wieder. Eine KI (Vision-Modell über OpenRouter) schlägt Name, Kategorie, Tags und Synonyme vor, du bestätigst sie in der Inbox.

![Suche](screenshots/web-suche.png)

- **Foto-zentriert:** Gegenstände erkennt man am Bild, Text ist zweitrangig. Keine Pflichtfelder beim Erfassen.
- **Offline-fähige App:** Die Android-App ist ein vollständiger Spiegel der Daten, das Erfassen klappt auch im Funkloch im Keller. Abgleich läuft im Hintergrund.
- **NFC und QR:** Jeder Ort hat eine Tag-URL. Die App beschreibt NTAG213/215/216 selbst, optional mit umkehrbarem Schreibschutz. Etiketten mit QR-Code druckt die Web-UI als PDF.
- **Sparsame KI:** Mehrere Bilder pro Anfrage, verkleinerte Bildversion, Monatsbudget, optional Batch-Modus zum halben Preis.
- **Ein Container, ein Port.** Alle fachlichen Einstellungen in der Web-UI.

| Suche mit Filtern | Gegenstand im Seitenpanel |
|---|---|
| ![Suchergebnis](screenshots/web-suchergebnis.png) | ![Detail](screenshots/web-detail.png) |
| **Orte mit Drag & Drop** | **Inbox** |
| ![Orte](screenshots/web-orte.png) | ![Inbox](screenshots/web-inbox.png) |
| **Etiketten** | **KI-Einstellungen** |
| ![Etiketten](screenshots/web-etiketten.png) | ![KI](screenshots/web-einstellungen-ki.png) |
| **Icons für Ort-Typen** | |
| ![Icon-Auswahl](screenshots/web-ort-typ-icons.png) | |

Die Web-Oberfläche folgt dem Entwurf in [docs/ui-prototype/inventa-web.html](docs/ui-prototype/inventa-web.html). Der Umsetzungsstand steht in [PLAN_WEB.md](PLAN_WEB.md).

### Web-Oberfläche im Überblick

- **Suche** (Startseite): großes Suchfeld (Taste `/`), Filter nach Bereich, Kategorie, Status und Erfassungsdatum. Suchbegriff und Filter stehen in der URL. Ohne Suchbegriff: offene KI-Vorschläge, die Orte der obersten Ebene und die zuletzt erfassten Gegenstände.
- **Gegenstand-Panel**: öffnet sich von überall rechts (Link per `?item=<id>`), mit Fotogalerie, Bearbeiten, Verschieben und Verlauf.
- **Inbox**: Liste und Prüfbereich nebeneinander. Bestätigen speichert die Änderungen gleich mit, „Rückgängig“ setzt den Vorschlag zurück. „Neu analysieren“ schickt die Korrekturen als Hinweis an die KI. Tastatur: ↑/↓, Enter, E, Leertaste.
- **Orte**: Baum mit Filter und Drag & Drop, Rechtsklick-Menü mit „Verschieben nach …“, Fotos per Drag & Drop hochladen (ein Foto = ein Gegenstand).
- **Etiketten**: Ortsauswahl, Bogenvorlage, „Start bei Etikett“ und eine Live-Vorschau mit echten QR-Codes.
- **Ohne Ort**: alle Gegenstände, die noch keinem Ort zugeordnet sind, mit „Einordnen“. Die Seitenleiste zeigt die Anzahl.
- **Entnehmen und Einlagern**: Im Gegenstand-Panel (oder per Rechtsklick im Ort) „Entnehmen“ mit Grund, z. B. „Ausgeliehen“ oder „Reparatur“. Der Gegenstand verlässt damit seinen Ort (er taucht dort nicht mehr auf), der bisherige Ort wird aber gemerkt und als „vorher in …“ angezeigt. Die Seite **Entnommen** listet alles, was gerade nicht an seinem Platz ist, mit Grund, Person und Datum. „Zurücklegen“ bringt ihn nach einer kurzen Rückfrage an den gemerkten Ort, „Anderswo …“ an einen anderen. In der Suche sind entnommene Gegenstände markiert.
- **Neu identifizieren**: im Gegenstand-Panel, optional mit Hinweis für die KI. Der neue Vorschlag landet in der Inbox.
- **Papierkorb**: Gelöschte Gegenstände (samt Fotos) und Orte landen im Papierkorb, direkt nach dem Löschen gibt es „Rückgängig“. Dort lassen sie sich wiederherstellen oder endgültig löschen. Ein wiederhergestellter Ort holt seine Unterorte und Gegenstände zurück, sofern sie seitdem nicht woandershin verschoben wurden. Nach einer einstellbaren Frist (Einstellungen → Allgemein, Standard 30 Tage) wird der Papierkorb automatisch geleert.

| Entnommen | Gegenstand entnommen | Ohne Ort |
|---|---|---|
| ![Entnommen](screenshots/web-entnommen.png) | ![Panel mit Entnommen-Hinweis](screenshots/web-detail-entnommen.png) | ![Ohne Ort](screenshots/web-ohne-ort.png) |

![Papierkorb](screenshots/web-papierkorb.png)
- **Einstellungen** (nur Admins): Karten mit eigenem Speichern-Knopf, ungespeicherte Änderungen werden markiert.
- **Passwort ändern**: Schlüssel-Symbol neben „Abmelden“ unten in der Seitenleiste. Ist der Login über Authentik eingeschaltet, heißt der Dialog „Anmeldung“ und zeigt zusätzlich die Verknüpfung mit Authentik (siehe [Login über Authentik](#login-über-authentik)).

  ![Passwort ändern](screenshots/web-passwort.png)
- Der Darkmode folgt der Systemeinstellung. Unter 768 px Breite ersetzt eine kompakte Leiste oben die Seitenleiste.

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

Fehlt der Datenordner, legt Docker ihn an. Ein kurzer Init-Container (`init-permissions`) übergibt ihn vor dem Start an `PUID:PGID`.

### Hinter Nginx Proxy Manager und Cloudflare

- **Proxy Host** auf `http://<docker-host>:8080`, SSL mit „Force SSL“. Websockets werden nicht benötigt.
- **Upload-Größe:** Unter *Advanced → Custom Nginx Configuration* `client_max_body_size 30m;` eintragen (mindestens so groß wie „Maximale Bildgröße“ in den Einstellungen, Standard 25 MB). Cloudflare erlaubt im Free-Plan bis 100 MB pro Request.
- **Weitergeleitete Header:** Inventa wertet `X-Forwarded-For/-Proto` und `CF-Connecting-IP` aus (Login-Rate-Limit, Secure-Cookie). Den Container-Port deshalb nicht direkt ins Internet freigeben, sondern nur über den Proxy erreichbar machen.
- **„Block Common Exploits“** im Proxy Host blockt Query-Strings wie `?next=/t/…` mit 403. Inventa kodiert die Weiterleitung nach dem Login deshalb (`?next=%2Ft%2F…`). Wer die Option nutzt, sollte auf Server-Version mit diesem Fix aktualisieren.
- **Nicht hinter eine Anmeldung stellen** (Cloudflare Access o. Ä.): `/.well-known/assetlinks.json` und, im Batch-Modus, `/ai-img/…` müssen ohne Login erreichbar sein. Alles andere schützt Inventa selbst.

## Erster Start

1. `http://<host>:8080` öffnen. Beim ersten Start erzeugt Inventa `secret.key` im Datenverzeichnis und zeigt den **Einrichtungsassistenten**.
2. **Administrator** anlegen.
3. **Öffentliche Basis-URL** eintragen, z. B. `https://inventa.example.org`. Sie steht in jedem NFC-Tag und QR-Code und sollte sich später nicht mehr ändern.
4. Optional den **OpenRouter-API-Key** eintragen. Er wird mit dem App-Secret verschlüsselt gespeichert und danach nur noch maskiert angezeigt (`sk-or-…abcd`).
5. Unter **Einstellungen** weitere Nutzer anlegen, Ort-Typen anpassen, KI-Modell und Budget wählen.

## Login über Authentik

Optional meldet man sich über [Authentik](https://goauthentik.io) an (OpenID Connect, Authorization Code Flow mit PKCE). Der Server ist der einzige OIDC-Client. Browser und App bekommen nie Tokens von Authentik, sondern wie beim Passwort-Login eine eigene Inventa-Sitzung bzw. ein Geräte-Token.

| Login-Seite | Dialog „Anmeldung“ |
|---|---|
| ![Login mit Authentik-Button](screenshots/web-login-authentik.png) | ![Anmeldung mit Authentik verbinden](screenshots/web-anmeldung-authentik.png) |

**Variablen** (in Portainer unter „Environment variables“, siehe `docker-compose.yml`):

| Variable | Standard | Bedeutung |
|---|---|---|
| `OIDC_ENABLED` | `false` | Schaltet Button und Routen frei. Ohne gibt es weder Button noch `/auth/oidc/*` (404). |
| `OIDC_ISSUER` | – | `https://auth.techkev.de/application/o/inventa/` (mit `/` am Ende, genau wie in der Discovery) |
| `OIDC_CLIENT_ID` | – | aus Authentik |
| `OIDC_CLIENT_SECRET` / `OIDC_CLIENT_SECRET_FILE` | – | Secret des confidential Clients, alternativ als Datei (Docker-Secret) |
| `OIDC_SCOPES` | `openid profile email` | |
| `OIDC_BUTTON_LABEL` | `Mit Authentik anmelden` | Text des Buttons in Web und App |
| `OIDC_ALLOWED_GROUPS` | leer | Optional, kommagetrennt (z. B. `Familie`). Dann muss der `groups`-Claim eine davon enthalten. Zusätzlich zur Gruppenbindung in Authentik. |
| `OIDC_ONLY` | `false` | Passwort-Login nur noch für Admins, die Login-Seite zeigt nur den Button. Notzugang: `/login?local=1`. |
| `OIDC_RP_LOGOUT` | `false` | Abmelden in Inventa meldet auch bei Authentik ab (`end_session_endpoint` mit `id_token_hint`). Ab Werk nur lokal, andere Apps bleiben angemeldet. |
| `APP_BASE_URL` | Basis-URL aus den Einstellungen | Öffentliche Adresse für die Redirect-URI, z. B. `https://inventa.techkev.de` |

`OIDC_AUTO_CREATE` gibt es bewusst nicht. Konten entstehen nie automatisch, ein unbekanntes Authentik-Konto bekommt „Kein Konto mit diesem Authentik-Login verknüpft. Bitte an den Admin wenden.“, und der Server schreibt dessen `sub` ins Log. Name, E-Mail und Rolle übernimmt Inventa nie aus Authentik.

**In Authentik** (OAuth2/OpenID-Provider, confidential):

- Redirect-URI (strict): `https://inventa.techkev.de/auth/oidc/callback`. Login-Start ist `/auth/oidc/login`.
- Post-Logout-Redirect (nur mit `OIDC_RP_LOGOUT`): `https://inventa.techkev.de/login`.
- Signatur mit RS256 (Zertifikat am Provider), Scopes `openid profile email`.

**Konten verknüpfen.** Die Zuordnung läuft nur über `(issuer, sub)`, nie über die E-Mail. Den `sub` zeigt Authentik am Benutzer, und nach einem abgelehnten Login steht er auch im Server-Log.

```bash
# im Container; der Issuer kommt aus OIDC_ISSUER
docker exec inventa inventa link-oidc kevin <sub>
docker exec inventa inventa link-oidc amelie <sub> --create --display-name Amelie   # legt ein Mitglied ohne Passwort an, falls es fehlt
docker exec inventa inventa unlink-oidc amelie
docker exec inventa inventa list-oidc
```

- **Selbst verknüpfen:** mit Passwort anmelden, Schlüssel-Symbol unten in der Seitenleiste → **Mit Authentik verbinden**. Lösen geht dort auch, aber nur mit Passwort, sonst würde man sich aussperren.
- **Admins:** Unter **Einstellungen → Benutzer** steht „Authentik“ bzw. „ohne Passwort“ am Benutzer. Im Menü lässt sich die Verknüpfung lösen. Neue Benutzer lassen sich ohne Passwort anlegen und melden sich dann nur über Authentik an.

**Notfallzugang:** Der Passwort-Login bleibt immer, für Admins auch mit `OIDC_ONLY` (`/login?local=1`). Ist Authentik nicht erreichbar, startet Inventa trotzdem, der Passwort-Login geht, und der Button meldet „Authentik ist gerade nicht erreichbar“. Discovery und Schlüssel lädt der Server erst bei Bedarf und hält sie im Speicher (Discovery 1 h, JWKS bis ein unbekannter Schlüssel auftaucht). Benutzer ohne Passwort warten bei einem Ausfall. Wer OIDC komplett loswerden will, setzt `OIDC_ENABLED=false` und deployt neu.

**Android-App:** Bietet der eingegebene Server den Login über Authentik an, zeigt die App den Button. Die App öffnet `/auth/oidc/login?client=android` in einem Custom Tab (System-Browser, keine WebView, damit Passkeys funktionieren). Der Server macht den OIDC-Flow und leitet am Ende auf `de.techkev.inventa://oidc?code=…` zurück (Debug-Build: `de.techkev.inventa.debug://`). Der Code gilt 60 Sekunden und nur einmal. Die App tauscht ihn zusammen mit einem Verifier, den nur sie kennt, gegen ihr normales Geräte-Token (`POST /api/auth/oidc/exchange`). Ein Client-Secret steckt nicht in der APK, und in Authentik gibt es nur den einen Client des Servers.

Sitzungen, Geräte-Tokens und Passwort-Logins funktionieren unverändert weiter. Inventa hat keine eigene 2FA, die MFA erzwingt Authentik.

## Android-App

Die signierte APK hängt an jedem [Release](https://github.com/tech-kev/inventa/releases). Beim ersten Start fragt die App nach dem Link zu deinem Inventa (z. B. `https://inventa.example.org`), Benutzername und Passwort, oder bietet [Mit Authentik anmelden](#login-über-authentik) an. Den Link kannst du auch per QR-Code eines gedruckten Etiketts übernehmen. Die App bekommt ein eigenes Geräte-Token, das in den Einstellungen unter **Benutzer & Geräte** sichtbar ist und dort widerrufen werden kann.

Die App kann alles, was die Web-Oberfläche kann. Sie hat zwei Tabs:

- **Home:** Suchfeld mit Filter-Button (Bereich, Kategorie, Status, Zeitraum), darunter „Meine Orte“. Ein Ort öffnet seine Ebene mit Nummer, Tag-Status, „Gegenstände erfassen“, Unterorten und Inhalt. Die Suche dort gilt nur für diesen Ort und seine Unterorte. Über „+ Ort“ und „Unterort“ legst du Orte an und beschreibst gleich den NFC-Tag. Lange drücken verschiebt einen Ort oder Gegenstand, per Tag-Scan oder aus der Liste.
- **Erfassen:** Tag anhalten, QR-Code scannen oder Ort aus der Liste wählen, dann fotografieren (4:3, Blitz Auto/An/Aus). Nach jedem Foto optional Notiz (Diktat über die Tastatur) und Menge, dann „Nächster Gegenstand“. Der Verlauf zeigt alles aus der laufenden Erfassung, dort kannst du nachbearbeiten und löschen. Fotos, Notizen und die offene Erfassung liegen sofort auf dem Gerät und überstehen auch einen Absturz. Funktioniert komplett offline.
- Ein **unbekannter NFC-Tag** im Erfassen-Tab legt direkt einen neuen Ort an und beschreibt den Tag.
- **Untere Navigation:** Home, **Inbox** (KI-Vorschläge prüfen, bearbeiten und bestätigen, „Alle mit hoher Sicherheit bestätigen“, „Jetzt analysieren“), Erfassen, **Ohne Ort** und **Entnommen**, jeweils mit Anzahl als Badge. Jeder Tab behält seinen eigenen Verlauf.
- **Gegenstand:** Foto antippen öffnet die Vollbildansicht (wischen, mit zwei Fingern oder Doppeltipp zoomen, Hauptfoto festlegen, löschen). „Foto hinzufügen“ nimmt weitere Fotos mit der Kamera auf oder übernimmt sie aus der Galerie. Dazu „Entnehmen“ mit Grund, „Wieder einlagern“ und „Neu identifizieren“ mit optionalem Hinweis für die KI. Hat der Gegenstand einen offenen KI-Vorschlag, lässt er sich dort direkt übernehmen oder anpassen, ohne Umweg über die Inbox. Entnommene Gegenstände verlassen ihren Ort, die App zeigt „Vorher hier“ an.
- **Einlagern:** „Zurücklegen“ in der Liste (mit Rückfrage) oder „Zurück nach …“ legt den Gegenstand an den gemerkten Ort. Alternativ den NFC-Tag der Box anhalten, ihren QR-Code scannen oder den Ort aus der Liste wählen.
- **Etikett drucken** im Menü eines Orts: PDF mit QR-Code, optional mit Unterorten und Startposition auf dem Bogen.
- **Papierkorb** (Profil → Papierkorb): gelöschte Gegenstände und Orte wiederherstellen oder endgültig löschen. Braucht eine Verbindung zum Server.
- **Zurück:** Die Android-Zurück-Geste funktioniert überall, auch aus Vollbild, Kamera, QR-Scan und Sheets heraus, mit Predictive Back: Vorwärts schiebt sich der neue Screen von rechts herein, zurück geht es spiegelbildlich nach rechts hinaus, beim Wischen folgt der Screen dem Finger.
- **Verwaltung** (Profil → Einstellungen, nur Admins): Basis-URL, KI (Modell, API-Key, Auslöser, Budget, Prompt, Kosten), Ort-Typen, Benutzer, Geräte, Backups und System mit Aktivität. Jeder kann dort sein Passwort ändern.
- Inbox-Aktionen, „Neu identifizieren“, Etiketten und Verwaltung brauchen eine Verbindung zum Server, alles andere geht auch offline.
- **Querformat abschalten** (Profil → Einstellungen → „Ins Querformat drehen“): Die App bleibt dann immer im Hochformat, unabhängig von der Drehung des Handys. Gilt nur für dieses Gerät. Auf Tablets ab Android 16 kann das System die Einstellung ignorieren.
- Oben rechts zeigt die Wolke den Sync-Status (synchron, ausstehend, offline, Fehler), das Profil führt zu den Einstellungen.

| Home | Ort | Gegenstand |
|---|---|---|
| ![Home mit Meine Orte](screenshots/app-home.png) | ![Ort-Ebene](screenshots/app-ort.png) | ![Detailansicht](screenshots/app-detail.png) |
| **Erfassen** | **Kamera und Notiz** | **Verlauf** |
| ![Erfassen-Start](screenshots/app-erfassen.png) | ![Kamera mit Notiz-Sheet](screenshots/app-kamera-notiz.png) | ![Verlauf der Erfassung](screenshots/app-verlauf.png) |
| **Filter** | **Neuer Ort** | **Verschieben** |
| ![Filter](screenshots/app-filter.png) | ![Neuer Ort](screenshots/app-neuer-ort.png) | ![Verschieben](screenshots/app-verschieben.png) |
| **Inbox** | **Entnommen** | **Gegenstand entnommen** |
| ![Inbox in der App](screenshots/app-inbox.png) | ![Entnommen](screenshots/app-entnommen.png) | ![Entnommener Gegenstand](screenshots/app-gegenstand-entnommen.png) |
| **Ohne Ort** | **Vollbild mit Zoom** | **Einlagern per Tag, QR oder Liste** |
| ![Ohne Ort](screenshots/app-ohne-ort.png) | ![Vollbild](screenshots/app-vollbild-zoom.png) | ![Einlagern](screenshots/app-einlagern.png) |
| **Papierkorb** | **Zurück-Geste** | **Zurücklegen** |
| ![Papierkorb](screenshots/app-papierkorb.png) | ![Predictive Back](screenshots/app-zurueck-geste.png) | ![Zurücklegen mit Rückfrage](screenshots/app-zuruecklegen.png) |

Release-Builds und die nötigen GitHub-Secrets: [docs/release-secrets.md](docs/release-secrets.md).

### Tags und Links

NFC-Tags öffnen den Ort in der App, egal unter welcher Adresse dein Server läuft, auch wenn die App gerade geschlossen ist. In der App werden Tags und QR-Codes immer erkannt.

Ab App-Version 0.3.0 schreibt die App hinter die URL zusätzlich einen Android-App-Record (AAR). Ohne ihn kann Android einen Tag auch an Chrome geben, weil Chrome sich ebenfalls für Web-Adressen auf NFC-Tags meldet. Ältere Tags rüstet die App ab 0.4.1 selbst nach: Tag einmal bei geöffneter App auf dem Home-Bildschirm scannen, die App schreibt dann dieselbe URL mit AAR zurück (Meldung „Tag aktualisiert“). Alternativ Ort öffnen → **Tag ändern**. Die Android-Einstellung „Standardmäßig öffnen“ betrifft nur angeklickte Links, nicht NFC-Tags. iPhones und Handys ohne App lesen weiter nur die URL. Auf einem Android-Handy ohne Inventa schlägt Android wegen des AAR den Play Store vor.

Nur für angeklickte Links (z. B. eine Tag-URL im Chat) braucht Android zusätzlich einen verifizierten App Link. Der Host muss dafür beim Build feststehen. Das ist optional, siehe [docs/app-links.md](docs/app-links.md).

## Tags beschreiben

1. NTAG213, NTAG215 oder NTAG216 besorgen (Aufkleber oder Schlüsselanhänger, gibt es günstig im 50er-Pack).
2. In der App den Ort öffnen, **Tag zuordnen** tippen und den Tag an die Rückseite halten. Bei einem neuen Ort geht das direkt beim Anlegen („Anlegen und Tag beschreiben“).
3. Gehört der Tag schon zu einem anderen Ort, fragt die App vor dem Überschreiben nach.

Standardmäßig setzt die App einen **Schreibschutz per Passwort** (Lesen bleibt für jedes Handy frei). Das Passwort gilt serverweit, der Server leitet es aus dem App-Secret ab. Die App speichert es beim Sync und kann Tags deshalb auch offline schützen und neu beschreiben. Lock-Bits werden nie gesetzt, der Schutz ist umkehrbar. Hintergründe: [docs/nfc.md](docs/nfc.md).

Etiketten druckst du in der Web-UI unter **Etiketten** (oder in der App über das Menü eines Orts): Orte auswählen, Bogen wählen (z. B. 70 × 37 mm oder 48,5 × 25,4 mm, auch eigene Maße und angebrochene Bögen), optional 2 Etiketten pro Ort. Beim Drucken „Tatsächliche Größe“ wählen.

## KI-Erkennung

Neue Gegenstände mit Foto kommen in eine Warteschlange. Je nach Einstellung analysiert Inventa sie automatisch (nach X Minuten ohne neue Gegenstände oder ab N Stück) oder erst per Knopf in der Inbox. „Jetzt analysieren“ gibt es in beiden Modi. Es nimmt auch Gegenstände ohne Namen mit, bei denen die KI aufgegeben hatte oder die hochgeladen wurden, als die KI aus war. Die Notiz aus der App hat Vorrang vor der Bilderkennung. Kosten jeder Anfrage werden gespeichert. Ist das Monatsbudget erreicht, pausiert die Analyse sichtbar. Details: [docs/ki.md](docs/ki.md).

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

**Icons für Ort-Typen** kommen für Web, App und Etiketten aus einer Quelle: SVG nach `server/inventa/assets/icons/` legen, im `CATALOG` in `scripts/gen_icons.py` eintragen und `python3 scripts/gen_icons.py` ausführen. Bestehende Schlüssel nie umbenennen, sie stehen in der Datenbank.
