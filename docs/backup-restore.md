# Backup und Wiederherstellung

## Was gesichert wird

| Weg | Inhalt | Ablage |
|---|---|---|
| Nächtliches Backup | Datenbank (`inventa.db`), konsistent über die SQLite-Online-Backup-API | `/data/backups/inventa-JJJJMMTT-HHMMSS.db` |
| „Backup jetzt erstellen“ | wie oben | wie oben |
| „Export als ZIP“ | Datenbank, alle Fotos und `secret.key` | Download im Browser |

Uhrzeit und Anzahl der aufbewahrten Backups stehen unter **Einstellungen → System**. Die Uhrzeit richtet sich nach der Zeitzone des Containers (`TZ` in `docker-compose.yml`, Standard `Europe/Berlin`).

Die nächtlichen Backups enthalten **keine Fotos**. Fotos liegen unter `/data/photos` und sollten zusätzlich vom Host gesichert werden (z. B. mit dem gesamten `DATA_DIR`), oder regelmäßig per ZIP-Export.

`secret.key` ist wichtig: Mit diesem Schlüssel ist der OpenRouter-API-Key verschlüsselt und daraus werden die NFC-Passwörter abgeleitet. Ohne ihn lassen sich schreibgeschützte Tags nicht mehr neu beschreiben, und der API-Key muss neu eingetragen werden. Der ZIP-Export enthält ihn, bewahre das ZIP deshalb sicher auf.

## Wiederherstellen aus einem nächtlichen Backup

1. Container stoppen: `docker compose stop inventa`
2. Im Datenverzeichnis die aktuelle Datenbank beiseitelegen:
   ```bash
   cd /srv/mergerfs/maindrive/AppData/Inventa
   mkdir -p restore-alt && mv inventa.db inventa.db-wal inventa.db-shm restore-alt/ 2>/dev/null
   ```
3. Backup als neue Datenbank einsetzen:
   ```bash
   cp backups/inventa-20261209-030000.db inventa.db
   chown 1000:100 inventa.db
   ```
4. Container starten: `docker compose start inventa`. Ausstehende Migrationen laufen beim Start automatisch.

Die Fotos bleiben dabei unverändert. Fotos, die nach dem Backup aufgenommen wurden, sind danach keinem Gegenstand mehr zugeordnet. Sie stören nicht, belegen aber Platz.

## Wiederherstellen aus einem ZIP-Export

1. Container stoppen.
2. Datenverzeichnis leeren oder ein neues anlegen.
3. ZIP dort entpacken: `unzip inventa-export.zip -d /srv/mergerfs/maindrive/AppData/Inventa`
4. Rechte setzen: `chown -R 1000:100 /srv/mergerfs/maindrive/AppData/Inventa`
5. Container starten.

## Nach einer Wiederherstellung

Die Android-Apps haben eventuell einen neueren Stand als der Server. Beim nächsten Sync schicken sie ihre lokalen Änderungen erneut. Am saubersten ist es, in der App unter **Einstellungen → Lokale Daten zurücksetzen** einen kompletten Neuabgleich zu starten.
