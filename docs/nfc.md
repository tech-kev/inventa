# NFC-Tags

## Inhalt

Jeder Ort hat einen zufälligen `tag_token` (128 Bit, base62). Auf dem Tag steht als erster NDEF-Record die URI

```
{Basis-URL}/t/{tag_token}
```

Dieselbe URL steckt im QR-Code des Etiketts. Ohne Anmeldung verrät sie nichts: Der Browser landet beim Login, die App öffnet den Ort aus ihrem lokalen Spiegel.

Seit App-Version 0.3.0 folgt als zweiter Record ein Android Application Record (`android.com:pkg`, Paket `de.techkev.inventa`). Hintergrund: Chrome meldet sich ebenfalls für `NDEF_DISCOVERED` mit http(s)-URLs. Mit nur der URL auf dem Tag konnte Android den Scan deshalb an den Browser geben statt an die App. Mit dem AAR öffnet Android immer Inventa, die App liest die URL dann aus dem Tag. Passt beides nicht auf den Tag, schreibt die App nur die URL. Ältere Tags ohne AAR ergänzt die App ab 0.4.1 beim Scan in der App automatisch: gleiche URL plus AAR, Schreibschutz bleibt wie er ist. Die erste Seite (TLV-Länge, Record-Header) schreibt sie zuletzt, ein abgebrochener Schreibvorgang hinterlässt also weiter die alte, lesbare URL. Andere Lesegeräte (iPhone, Handys ohne App) werten weiter nur den ersten Record aus; ein Android-Handy ohne Inventa schlägt wegen des AAR den Play Store vor.

## Unterstützte Tags

NTAG213 (144 Byte), NTAG215 (504 Byte), NTAG216 (888 Byte). URL und AAR brauchen zusammen rund 90 Byte, NTAG213 reicht also. Andere NDEF-fähige Tags beschreibt die App ohne Schreibschutz.

## Schreibschutz

Ist **Einstellungen → NFC → Schreibschutz** an (Standard), richtet die App nach dem Schreiben den Passwortschutz der NTAG21x ein:

| Feld | Wert |
|---|---|
| `AUTH0` | erste Nutzerseite (4): Schreiben ab hier nur mit Passwort |
| `PROT` | 0: Lesen bleibt frei |
| `PWD` | serverweit gleich: 4 Byte per HKDF aus dem App-Secret |
| `PACK` | fester Wert `0x49 0x56` |
| `AUTHLIM` | 0: keine Sperre nach Fehlversuchen |

Das Passwort gilt für alle Tags eines Servers und ändert sich nie. Die Web-UI zeigt es unter **Einstellungen → NFC** an (nur lesend). Die App bekommt es authentifiziert beim Sync (`/api/auth/me`), speichert es und kann Tags damit auch offline schützen und neu beschreiben, ohne den Server zu fragen.

Ausgeschlossen ist alles Irreversible: Die App schreibt nie die statischen oder dynamischen Lock-Bytes, setzt nie `CFGLCK` und nie `AUTHLIM`. Wird der Schreibschutz in den Einstellungen abgeschaltet, entfernt die App ihn beim nächsten Beschreiben eines Tags wieder (`AUTH0 = 0xFF`).

Kennt die App das Passwort noch nicht (vor dem ersten Sync mit einem Server ab v0.5.3), schreibt sie ohne Schutz und ergänzt ihn beim nächsten Scan des Tags.

**Tags von vor v0.5.3** sind mit einem eigenen Passwort pro Tag geschützt (erste 4 Byte von `HMAC-SHA256(App-Secret, tag_token)`). Die App probiert beim Neubeschreiben erst das serverweite Passwort, dann das alte des Orts (kommt mit dem Sync, für noch unbekannte Orte über `/api/nfc/password`). Danach trägt der Tag das serverweite Passwort.

**Wichtig:** Das Passwort hängt am App-Secret (`/data/secret.key`). Geht es verloren, lassen sich geschützte Tags nicht mehr neu beschreiben (lesen und benutzen funktioniert weiter). `secret.key` deshalb mitsichern, siehe [backup-restore.md](backup-restore.md).

## Überschreiben

Liest die App auf dem Tag die URL eines anderen Orts oder ist die Chip-UID schon einem anderen Ort zugeordnet, fragt sie vor dem Überschreiben nach. Nach dem Schreiben meldet sie die UID an den Server. Der alte Ort verliert seine Zuordnung.
