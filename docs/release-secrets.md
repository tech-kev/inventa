# Android-Release: Secrets und Variablen

Der Workflow `.github/workflows/android.yml` baut bei jedem Tag `v*` (z. B. `v0.2.0`) eine signierte Release-APK und hängt sie an das GitHub-Release. Der Keystore liegt nie im Repo.

## 1. Keystore einmalig erzeugen (lokal, sicher aufbewahren)

```bash
keytool -genkeypair -v -keystore inventa-release.jks -alias inventa \
  -keyalg RSA -keysize 4096 -validity 10000
```

Den Keystore und die Passwörter gut sichern (z. B. Passwortmanager). Ohne ihn lassen sich keine Updates mehr installieren, die App müsste neu installiert werden.

## 2. Repository-Secrets anlegen

GitHub → Repository → Settings → Secrets and variables → Actions → **Secrets**:

| Secret | Inhalt |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | `base64 -w0 inventa-release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | Passwort des Keystores |
| `ANDROID_KEY_ALIAS` | `inventa` (oder der gewählte Alias) |
| `ANDROID_KEY_PASSWORD` | Passwort des Schlüssels |

Mit der GitHub-CLI:

```bash
gh secret set ANDROID_KEYSTORE_BASE64 < <(base64 -w0 inventa-release.jks)
gh secret set ANDROID_KEYSTORE_PASSWORD
gh secret set ANDROID_KEY_ALIAS --body inventa
gh secret set ANDROID_KEY_PASSWORD
```

## 3. Variable für App Links

Unter **Variables** (nicht Secrets):

| Variable | Beispiel | Wofür |
|---|---|---|
| `APP_LINK_HOST` | `inventa.example.org` | Host der Tag-URLs. Android braucht ihn beim Build im Manifest, damit `https://<host>/t/…` und NFC-Tags direkt die App öffnen. |

Ohne die Variable funktioniert die App trotzdem; Tags und QR-Codes werden dann nur innerhalb der App erkannt (Scannen in der App, Erfassen, Verschieben), nicht beim Antippen eines Links oder wenn die App geschlossen ist.

## 4. Fingerprint in Inventa eintragen

```bash
keytool -list -v -keystore inventa-release.jks -alias inventa | grep SHA256
```

Wert in Inventa unter **Einstellungen → Allgemein → Android App Links** speichern (siehe [app-links.md](app-links.md)).

## 5. Release auslösen

```bash
git tag v0.2.0 && git push origin v0.2.0
```

Das Docker-Image bekommt dabei automatisch die Tags `0.2.0` und `0.2` zusätzlich zu `latest`.
