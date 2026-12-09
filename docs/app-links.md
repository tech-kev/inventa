# Android App Links einrichten

Tag-URLs (`https://inventa.example.org/t/…`) sollen direkt die App öffnen und nicht den Browser. Dafür prüft Android beim Installieren der App die Datei `/.well-known/assetlinks.json` auf deinem Server.

## 1. Fingerprint des Signaturzertifikats ermitteln

Der Fingerprint gehört zum Schlüssel, mit dem die APK signiert ist (siehe [release-secrets.md](release-secrets.md)).

```bash
keytool -list -v -keystore inventa-release.jks -alias inventa | grep SHA256
```

Für eine heruntergeladene APK geht auch:

```bash
apksigner verify --print-certs inventa.apk | grep SHA-256
```

## 2. In Inventa eintragen

**Einstellungen → Allgemein → Android App Links**: Paketname (`de.techkev.inventa`) und Fingerprint (Format `AB:CD:…`, ein Eintrag pro Zeile) speichern.

Prüfen: `https://inventa.example.org/.well-known/assetlinks.json` muss die Daten als JSON liefern, ohne Login und ohne Weiterleitung.

## 3. Reverse-Proxy

Nginx Proxy Manager und Cloudflare dürfen `/.well-known/assetlinks.json` nicht umleiten oder hinter eine Anmeldung (z. B. Cloudflare Access) stellen. Android folgt keinen Redirects.

## 4. Auf dem Handy prüfen

Nach dem Installieren der App:

```bash
adb shell pm get-app-links de.techkev.inventa
```

Die Domain muss `verified` zeigen. Sonst: App deinstallieren, assetlinks prüfen, neu installieren. Manuell geht es auch unter **Android-Einstellungen → Apps → Inventa → Standardmäßig öffnen → Link hinzufügen**.
