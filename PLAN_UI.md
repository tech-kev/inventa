# Umsetzungsplan: neue App-UI (Android)

Grundlage: `docs/ui-prototype/inventa-app.html` (Layout-Referenz) und der UI-Prompt.
Branch: `feat/app-ui-redesign`.

## Navigation

| Vorher | Nachher |
|---|---|
| 4 Tabs: Suchen, Erfassen, Inbox, Orte | 2 Tabs: **Home**, **Erfassen** (M3-`NavigationBar`, Pill-Indikator) |
| Start: `SearchRoute` | Start: `HomeRoute` |
| `InboxRoute`, `InboxScreen`, Inbox-Zähler im `AppViewModel` | entfällt (KI-Vorschläge nur in der Web-UI) |
| `LocationsRoute`, `LocationsScreen` (Baum) | entfällt als Screen, Baum lebt als `LocationPickerSheet` weiter |
| `ScanRoute`, `ScanScreen` (QR aus der Suche) | entfällt, QR-Scan sitzt im Erfassen-Tab und im Verschieben-Screen |
| `CaptureRoute(locationId)` öffnet Vollbild-Kamera | `CaptureRoute` ist der Erfassen-Tab mit Phasen Start, Kamera, Verlauf, QR, Fertig |

Erfassen-Anfragen aus anderen Screens („Gegenstände erfassen“, „Jetzt erfassen“) laufen über
den Singleton `CaptureLauncher`: Ort setzen, dann zum Tab wechseln. Kamera, QR und Verlauf blenden
die Bottom-Navigation über `LocalChrome` aus. Der Verschieben-Screen bleibt Vollbild.

## Screens: Prototyp → Composable

| Prototyp | Composable | Status |
|---|---|---|
| Home, oberste Ebene | `ui/home/HomeScreen.kt` (`HomeScreen`, `HomeViewModel`) | neu, ersetzt `SearchScreen` |
| Home, Ort-Ebene | `ui/home/LocationScreen.kt` (`LocationScreen`, `LocationViewModel`) | umgebaut |
| Home, Detailansicht | `ui/items/ItemScreen.kt` | umgebaut |
| Sheet: Filter | `ui/home/FilterSheet.kt` | neu |
| Sheet: Ort anlegen / Tag | `ui/locations/NewLocationSheet.kt` (3 Schritte, nutzt `WriteTagViewModel`) | neu, ersetzt `LocationEditDialog` beim Anlegen |
| Ort aus Liste wählen | `ui/locations/LocationPickerSheet.kt` | aus `CaptureScreen` herausgelöst |
| Erfassen, Start | `ui/capture/CaptureScreen.kt` → `CaptureStart` | neu |
| Erfassen, Kamera + Notiz-Sheet | `CaptureCamera`, `NoteSheet` | umgebaut |
| Erfassen, Verlauf | `ui/capture/CaptureHistory.kt` (+ Bearbeiten-Sheet) | neu |
| Erfassen, Fertig | `CaptureDone` | umgebaut |
| Verschieben | `ui/move/MoveScreen.kt` | umgestaltet: Tag scannen und Liste gleichrangig |

Gemeinsame Bausteine in `ui/components/`: `Lucide.kt` (Icons als `ImageVector` aus den
Lucide-Pfaden des Prototyps), `Cards.kt` (Ort-Karte, Treffer-Zeile, Inhalt-Zeile, Thumbnail,
Suchfeld mit Filter-Button, Buttons, Chips), `Theme.kt` mit festen Farben (`InventaColors`, hell und
dunkel) und Inter (gebündelte Variable-Font, Gewichte 400–800).

## Daten

### Room-Migration 1 → 2
Neue Tabelle `capture_sessions` (nur lokal, wird nicht synchronisiert):
`id TEXT PK, locationId TEXT NOT NULL, startedAt INTEGER NOT NULL, finishedAt INTEGER NULL,
currentItemId TEXT NULL, itemIds TEXT NOT NULL (JSON-Liste)`.
`MIGRATION_1_2` legt die Tabelle per SQL an, keine destruktive Migration. Ein Robolectric-Test
prüft die Migration gegen die exportierten Schemas.

### Neue DAO-Queries
- `CaptureSessionDao`: `observeOpen()`, `open()`, `get(id)`, `observe(id)`, `upsert`, `delete`.
- `ItemDao.observeCategories()`: `SELECT DISTINCT category` (für den Filter).
- `ItemDao.observeByIds(ids)`, `PhotoDao.observeForItems(ids)`: Verlauf aus der DB.
- `OutboxDao.observeKeys()`: Upload-Status pro Gegenstand im Verlauf.

### Suche mit Filtern und Scope
`InventoryRepository.search(query, filter, limit)` mit `SearchFilter(scopeId, categories, areas,
status, since)`. Ohne Suchbegriff liefert sie alle Gegenstände, die die Filter erfüllen; mit
Suchbegriff wie bisher FTS plus Teilwort-Suche (Tags, Synonyme, Pfadtext), danach die Filter.
Die Filterlogik selbst ist eine reine Funktion (`SearchFilter.matches`) und unit-getestet.
Filter und Suchbegriff liegen pro Scope im `SavedStateHandle` des jeweiligen ViewModels.

### Capture-Session
`CaptureSessions` (Singleton): `start(locationId)`, `resumeOrStart(locationId)`, `addItem`,
`setCurrent`, `clearCurrent`, `removeItem`, `finish`, `reopen`, `discard`. Der Verlauf und die
Weiter-Karte lesen aus der DB. Notiz wird 500 ms entprellt gespeichert, Menge sofort. Ortswechsel
schließt die alte Session und startet eine neue. Unit-Tests: Start, Fortsetzen, Abschluss.

### Sonstiges
- `AppPrefs.flashMode` (Auto/An/Aus).
- `InventoryRepository.deletePhoto(id)` (Bearbeiten im Verlauf).
- Kamera: `ResolutionSelector` mit `RATIO_4_3` für Preview und ImageCapture, Blitz über
  `imageCaptureFlashMode`.

## Umsetzungsstand (10.12.2026)

Alles aus dem Plan ist umgesetzt. Gate lokal grün: `:app:assembleDebug`, `:app:testDebugUnitTest`
(28 Tests, davon 17 neu), `:app:lintDebug` (0 Fehler).

Im Emulator (Android 35, Debug-Build gegen den Dev-Server) durchgeklickt: Home, Ort-Ebene mit
Breadcrumb, Suche mit Filtern und Scope, Detailansicht, Verschieben, Neuer Ort mit Tag-Schritt
(Überspringen), Ort löschen, Erfassen über die Liste, Kamera mit Blitz-Zyklus und Banner-Hinweis,
„+ Foto“, Verlauf mit Bearbeiten, Foto löschen, Löschen mit Rückgängig, Fertig-Screen, „Zum Ort“,
Tab-Wechsel mit erhaltenem Stapel, Darkmode. Absturztest: Notiz getippt, App per `force-stop`
beendet, neu gestartet: Weiter-Karte erscheint, Notiz, Menge, Sheet und Foto sind wieder da.

Nicht auf echter Hardware geprüft (der Emulator hat kein NFC): Tag-Scan im Erfassen-Tab, unbekannter
Tag → neuer Ort, Tag schreiben samt Schreibschutz, Ortswechsel per Tag, Blitz an einer echten Kamera.
Die Logik dafür nutzt die bestehenden, unveränderten Bausteine (`NfcController`, `WriteTagViewModel`).

### Annahmen
- Beim Löschen im Verlauf-Bearbeiten-Sheet bleibt mindestens ein Foto übrig (das letzte Foto hat
  kein Löschen-X), damit ein Gegenstand nie ohne Bild an die KI geht.
- „Weiter erfassen“ auf dem Fertig-Screen setzt dieselbe Session fort (Zähler läuft weiter).
- „Fertig“ ohne einen einzigen Gegenstand verwirft die Session ohne Fertig-Screen.
- Ein Ortswechsel per Tag schließt die alte Session ab, ohne Fertig-Screen.
- Die Ort-Ebene zeigt wie im Prototyp keine Sync-Wolke, nur Home und Erfassen.
- Die Nummer im Neuer-Ort-Sheet zeigt online `max + 1` als „vorläufig“, offline „#neu“. Der Server
  vergibt Nummern für alle Typen, auch für Räume (der Prototyp zeigt dort „–“).
- Typfarben werden im Darkmode für Text und Icons aufgehellt, bis sie auf dunklen Karten lesbar sind.

### Nebenbei behoben
- `Feedback` nutzte `VibratorManager` (erst ab Android 12) ohne Versionsprüfung, bei minSdk 29.
  Auf Android 10 und 11 wäre das Scan-Feedback abgestürzt. Lint hat es gefunden.
