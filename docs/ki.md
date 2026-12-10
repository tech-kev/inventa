# KI-Pipeline

## Ablauf

1. Ein Gegenstand mit Foto bekommt den Status `ai_pending`, sobald das Foto auf dem Server ist.
2. Der Hintergrund-Job prüft jede Minute die Warteschlange:
   - **automatisch:** Analyse, wenn N Gegenstände warten oder seit X Minuten kein neuer dazugekommen ist,
   - **nur manuell:** erst nach „Jetzt analysieren“ in der Inbox (mit Anzahl und geschätzten Kosten).
3. An die KI geht nur eine verkleinerte JPEG-Version des Hauptfotos (lange Kante Standard 1024 px, Qualität einstellbar).
4. Nach erfolgreicher Analyse: Status `suggested`, Vorschlag in der Inbox. Die Vorschläge liegen getrennt von den bestätigten Feldern und werden erst beim Bestätigen übernommen. Was der Nutzer selbst eingetragen hat, gewinnt.
5. **Neu analysieren** (Inbox, `POST /api/items/{id}/reanalyze`): Der Gegenstand geht zurück auf `ai_pending`, der Versuchszähler startet neu. Hat der Nutzer Felder korrigiert, gehen sie als Hinweis mit („Korrektur des Nutzers zum letzten Vorschlag …“ im Kontextblock). Analysiert wird gezielt nur dieser Gegenstand, auch im manuellen Modus. Budget-Pause, Batch-Modus und maximale Versuche gelten wie sonst. Der Hinweis wird nach dem nächsten Vorschlag gelöscht.

## Sammelanfrage (Standard)

Bis zu N Bilder (Standard 8) in einer Chat-Completions-Anfrage. Vor jedem Bild steht ein Kontextblock:

```
Bild 3
item_id: 01a2…
Nutzer-Notiz: Ladegerät für Bosch 18V Akku
Menge: 1
Ort: Keller > Regal 2 > #012 Elektro
```

Die Antwort kommt als Structured Output (JSON-Schema, `strict`): eine Liste mit `item_id`, `name`, `description`, `category`, `tags[]`, `synonyms[]`, `confidence`. Der System-Prompt ist für alle Anfragen gleich, damit Anbieter ihn cachen können. Er ist unter **Einstellungen → KI** editierbar, „Standard wiederherstellen“ setzt ihn zurück.

Jeder Eintrag wird gegen das Schema geprüft. Fehlende oder kaputte Einträge werden einzeln neu eingereiht. Nach der eingestellten Zahl an Versuchen gibt Inventa auf, der Gegenstand bleibt ohne Vorschlag nutzbar.

## Batch-Modus

Nutzt die OpenRouter Batch API zum halben Preis, Ergebnisse kommen verzögert (Minuten bis Stunden).

- Die Batch API akzeptiert Bilder nur als öffentliche URLs. Inventa erzeugt pro Bild eine zufällige, signierte URL `{Basis-URL}/ai-img/{token}.jpg` (256 Bit, nur als Hash gespeichert, Gültigkeit Standard 48 h). Sie liefert ohne Login ausschließlich die verkleinerte KI-Version.
- Status wird einmal pro Minute abgefragt. Nach Abschluss oder Fehler werden alle Tokens des Batches sofort widerrufen und der Batch bei OpenRouter gelöscht.
- Rückfall auf Sammelanfrage, wenn das Modell keine Batch-Variante hat, die Basis-URL nicht öffentlich per https erreichbar ist, das Einreichen fehlschlägt oder der letzte Batch gescheitert ist. Der Grund steht in der Inbox.

## Kosten und Budget

OpenRouter liefert die Kosten jeder Antwort mit (`usage.cost`). Inventa speichert sie pro Anfrage und zeigt eine Monatsübersicht. Ist das Monatsbudget erreicht, pausiert die Analyse mit Hinweis in Inbox und App bis zum Monatswechsel (oder bis das Budget erhöht wird).

Die Modellliste in den Einstellungen kommt live von OpenRouter (`/models`), gefiltert auf Modelle mit Bild-Eingabe, mit Preisen je 1 Mio. Tokens und Kennzeichnung der Batch-Varianten. „Testen“ analysiert ein Beispielbild und zeigt Ergebnis und Kosten.

## Datenschutz

Der API-Key liegt verschlüsselt in der Datenbank, wird nie im Klartext ausgegeben oder geloggt. An OpenRouter gehen nur die verkleinerten Bilder, Notiz, Menge und Ortspfad der zu analysierenden Gegenstände.
