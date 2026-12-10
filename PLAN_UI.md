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

## Umsetzungsstand
Siehe Abschnitt am Ende, wird nach der Umsetzung aktualisiert.
