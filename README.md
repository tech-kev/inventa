# Inventa

Selbstgehostetes Haushalts-Inventar: Gegenstände in Kisten, Regalen und Schränken fotografieren, per NFC-Tag oder QR-Code einem Ort zuordnen und später über die Suche wiederfinden. Eine KI (über OpenRouter) schlägt Namen, Kategorie und Tags vor.

> Status: in Entwicklung. Die ausführliche Anleitung folgt mit den weiteren Phasen.

## Schnellstart

```bash
docker compose up -d
```

Danach `http://<host>:8080` öffnen. Der Einrichtungsassistent legt das Admin-Konto an und fragt nach der öffentlichen Adresse.

| Variable | Standard | Bedeutung |
|---|---|---|
| `HOST_PORT` | `8080` | Port auf dem Host |
| `DATA_DIR` | `/srv/mergerfs/maindrive/AppData/Inventa` | Datenverzeichnis (Datenbank, Fotos, Backups, `secret.key`) |
| `PUID` / `PGID` | `1000` / `100` | Benutzer und Gruppe, unter denen der Container läuft |

Alle weiteren Einstellungen liegen in der Datenbank und werden in der Web-UI unter **Einstellungen** gepflegt.

## Entwicklung

```bash
# Server
cd server
python3 -m venv .venv && .venv/bin/pip install -e '.[dev]'
INVENTA_DATA_DIR=/tmp/inventa-dev .venv/bin/uvicorn inventa.main:app --port 4810 --reload
.venv/bin/python -m pytest

# Web (Vite-Dev-Server mit Proxy auf den Server)
cd web
npm install
INVENTA_BACKEND=http://127.0.0.1:4810 npm run dev
```

`INVENTA_DATA_DIR` ist nur für die Entwicklung gedacht. Im Container ist der Datenpfad fest `/data`.
