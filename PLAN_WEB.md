# Umsetzungsplan: neue Web-Oberfläche

Branch `feat/web-ui-redesign`. Layout-Referenz: [docs/ui-prototype/inventa-web.html](docs/ui-prototype/inventa-web.html).
Die Android-App bleibt unverändert, das Backend wird nur additiv erweitert.

## Grundlagen

| Thema | Umsetzung |
|---|---|
| Farben | Theme-Tokens in `web/src/index.css` (shadcn-Schema plus eigene Tokens: `tonal`, `nav-active`, `divider`, `label`, `success`, `warn`, `danger`, `highlight`, `grip`). Darkmode über `.dark` (prefers-color-scheme wie bisher), Werte aus den Tokens abgeleitet. |
| Schatten, Radien | `shadow-card`, `shadow-primary` als Theme-Tokens, Radien als arbitrary values (`rounded-[20px]` usw.) wie im Prototyp. |
| Schrift | Inter (`@fontsource-variable/inter`) statt Geist, Basisgröße 14 px. |
| Typfarben | `TypeTile`: Typfarbe mit 10 % Alpha als Hintergrund, Nummern in Typfarbe (im Darkmode per `color-mix` aufgehellt). |
| Fotos | `PhotoTile` zeigt immer das echte Foto (object-fit cover). Nur ohne Foto erscheint eine farbige Kategorie-Kachel mit Icon. |
| Bausteine | `components/ui/button.tsx`, `input.tsx`, `switch.tsx`, `sonner.tsx` auf die Prototyp-Maße umgestellt. Neue kleine Bausteine in `components/kit.tsx` (Card, Chip, Field, SectionTitle, Kbd, Stepper). |

## Mapping Prototyp → Komponenten

| Prototyp-Bereich | Komponente | Art |
|---|---|---|
| Seitenleiste | `components/AppShell.tsx` (Sidebar, MobileNav, SyncCard, UserRow) | umgebaut |
| Schnellsuche | `components/CommandSearch.tsx` | Optik, „/“ fokussiert auf der Suchseite das große Feld |
| Suche (Start, Filter, Ergebnisse) | `pages/SearchPage.tsx`, `components/search/*` (FilterPanel, ResultRow, InboxBanner, RootCards, RecentGrid) | umgebaut |
| Inbox | `pages/InboxPage.tsx`, `components/inbox/*` (InboxList, ReviewPane) | neu aufgebaut, Logik übernommen |
| Orte: Baum | `components/LocationTree.tsx` | umgebaut (Filter, Typ-Kacheln, Griff, Kontextmenü) |
| Orte: Inhalt | `pages/LocationsPage.tsx`, `components/locations/*` (LocationHeader, ChildCards, ItemTile, UploadZone, UploadProgress) | umgebaut |
| Detail-Panel | `components/ItemPanel.tsx` (ersetzt `ItemDialog.tsx`) | neu, Formular-Logik aus ItemDialog |
| Verschieben-Dialog | `components/MoveDialog.tsx` (LocationPicker) | neu |
| Etiketten | `pages/LabelsPage.tsx`, `components/LabelSheet.tsx` | umgebaut |
| Einstellungen | `pages/SettingsPage.tsx` (vertikale Navigation), `pages/settings/*` als Karten | umgebaut, alle Felder bleiben |
| Login, Einrichtung | `pages/LoginPage.tsx`, `pages/SetupPage.tsx` | nur Optik |
| Toast | sonner unten mittig, dunkel, Aktion „Rückgängig“ | umgestellt |

Entfällt: `components/ItemCard.tsx` (ersetzt durch `ItemTile`), `components/ItemDialog.tsx` (ersetzt durch `ItemPanel`), Größen-Schieberegler im Orte-Grid (der Entwurf legt 168 px fest).

## URL-Zustand

- Suche: `/?q=…&bereich=<id>&kategorie=<name>&status=bestaetigt|offen&erfasst=7|30` (mehrfach möglich bei bereich und kategorie).
- Detail-Panel: `?item=<id>` auf jeder Seite, Esc schließt.
- Inbox: `/inbox?auswahl=<id>` wählt einen Eintrag vor (aus dem Detail-Panel).
- Etiketten: `/etiketten?orte=<id>,<id>` wie bisher.
- Einstellungen: `/einstellungen#ki` wie bisher.

## Backend-Erweiterungen

1. `GET /api/search`: optionale Filter `category` (mehrfach), `area` (mehrfach, ID eines Orts der obersten Ebene inkl. Teilbaum), `status` (`confirmed` | `open`), `since_days`, `location_id` (Teilbaum). Mit Filter, aber ohne Suchbegriff liefert die Suche die neuesten passenden Gegenstände.
2. `GET /api/categories`: vorhandene Kategorien mit Anzahl (für Filter-Chips und die Kategorie-Auswahl in der Inbox).
3. `POST /api/items/{id}/reanalyze`: setzt einen Gegenstand zurück in die KI-Warteschlange, optional mit einem Hinweis (Korrekturen des Nutzers). Nutzt die bestehende Pipeline, also Budget-Pause, Batch-Modus und Versuchszähler. Analysiert wird gezielt nur dieser Gegenstand. Neue Spalte `items.ai_hint` (Alembic-Migration 0003, rückwärtskompatibel, nicht Teil der Sync-API).
4. Bestätigen samt Änderungen: `PATCH /api/items/{id}` mit den Feldern und `status: "confirmed"` ist bereits eine einzige Transaktion. Rückgängig setzt per PATCH die vorherigen Werte und `status: "suggested"`. Kein neuer Endpunkt nötig, dafür ein Test.
5. `GET /api/auth/me` liefert zusätzlich `max_upload_mb`, damit auch Mitglieder die Bildgröße vor dem Upload prüfen können.
6. `GET /api/admin/users` liefert zusätzlich `last_active` (letzte Aktivität aus Geräten, Sitzungen und Aktivitätslog) für „zuletzt aktiv“.

Alle Erweiterungen sind additiv, die von der App genutzten Verträge (Sync, Auth, Tags, Fotos) bleiben unverändert.

## Reihenfolge

1. Prototyp ablegen, Plan
2. Backend: Suche mit Filtern und Kategorien, Neu-Analyse, `me`/`users`-Felder, Tests
3. Theme-Tokens, Schrift, Basis-Bausteine
4. Shell, Detail-Panel
5. Suche, Inbox, Orte, Etiketten, Einstellungen, Login/Setup
6. Build, Lint, pytest, Screenshots, README, PR

## Umsetzungsstand

- [ ] Prototyp und Plan
- [ ] Backend
- [ ] Theme und Bausteine
- [ ] Shell und Detail-Panel
- [ ] Suche
- [ ] Inbox
- [ ] Orte
- [ ] Etiketten
- [ ] Einstellungen
- [ ] Login und Einrichtung
- [ ] Screenshots, README, PR
