"""Functional settings stored in the database (key/value JSON)."""

from __future__ import annotations

from typing import Any

from sqlalchemy.orm import Session

from . import security
from .models import Setting

DEFAULT_AI_PROMPT = """Du bist ein Assistent für ein Haushalts-Inventar. Du bekommst Fotos von Gegenständen, die in Kisten, Regalen und Schränken gelagert werden. Zu jedem Foto gibt es einen Kontextblock mit item_id, Nutzer-Notiz, Menge und Ortspfad.

Regeln:
- Liefere für jedes Bild genau einen Eintrag mit der item_id aus dem Kontextblock.
- Die Nutzer-Notiz hat Vorrang vor deiner eigenen Bilderkennung. Beschreibt die Notiz den Gegenstand (z. B. "Ladegerät für Bosch 18V Akku"), übernimm diese Bezeichnung als Namen.
- name: kurz und eindeutig, wie man den Gegenstand suchen würde (z. B. "Akku-Bohrschrauber Bosch GSR 18V").
- description: ein bis zwei sachliche Sätze (Marke, Modell, Farbe, Zustand, Besonderheiten), soweit erkennbar.
- category: eine allgemeine Kategorie (z. B. Werkzeug, Elektronik, Küche, Deko, Kleidung, Spielzeug, Dokumente, Haushalt, Garten, Sport, Bastelbedarf).
- tags: 3 bis 8 Schlagworte auf Deutsch, dazu gängige englische Begriffe.
- synonyms: alternative Bezeichnungen auf Deutsch und Englisch, unter denen man den Gegenstand suchen könnte.
- confidence: 0 bis 1, wie sicher du dir bei Name und Kategorie bist.
- Antworte ausschließlich auf Deutsch (außer den englischen Zusatzbegriffen bei tags und synonyms).
- Erfinde keine Marken oder Modelle, die nicht erkennbar sind."""

DEFAULT_LOCATION_TYPES = [
    ("Box", "package", "#d97706"),
    ("Regalfach", "layers", "#2563eb"),
    ("Regal", "library", "#7c3aed"),
    ("Schrank", "archive", "#059669"),
    ("Schublade", "inbox", "#db2777"),
    ("Raum", "door-open", "#475569"),
    ("Freifläche", "square-dashed", "#0891b2"),
]

LABEL_TEMPLATES = {
    "a4_70x37": {"name": "A4, 70 × 37 mm (3 × 8)", "page_w": 210, "page_h": 297, "label_w": 70, "label_h": 37,
                 "cols": 3, "rows": 8, "margin_left": 0, "margin_top": 0.5, "gap_x": 0, "gap_y": 0},
    "a4_70x36": {"name": "A4, 70 × 36 mm (3 × 8)", "page_w": 210, "page_h": 297, "label_w": 70, "label_h": 36,
                 "cols": 3, "rows": 8, "margin_left": 0, "margin_top": 4.5, "gap_x": 0, "gap_y": 0},
    "a4_48_5x25_4": {"name": "A4, 48,5 × 25,4 mm (4 × 10)", "page_w": 210, "page_h": 297, "label_w": 48.5,
                     "label_h": 25.4, "cols": 4, "rows": 10, "margin_left": 8, "margin_top": 21.5, "gap_x": 0,
                     "gap_y": 0},
    "a4_105x48": {"name": "A4, 105 × 48 mm (2 × 6)", "page_w": 210, "page_h": 297, "label_w": 105,
                  "label_h": 48, "cols": 2, "rows": 6, "margin_left": 0, "margin_top": 4.5, "gap_x": 0, "gap_y": 0},
    "a4_63_5x38_1": {"name": "A4, 63,5 × 38,1 mm (3 × 7)", "page_w": 210, "page_h": 297, "label_w": 63.5,
                     "label_h": 38.1, "cols": 3, "rows": 7, "margin_left": 7.2, "margin_top": 15.1, "gap_x": 2.5,
                     "gap_y": 0},
}

DEFAULTS: dict[str, Any] = {
    "setup_complete": False,
    "base_url": "",
    "app_package_name": "de.techkev.inventa",
    "app_cert_fingerprints": [],
    "max_upload_mb": 25,
    # AI
    "ai_enabled": True,
    "ai_model": "google/gemini-3.5-flash-lite",
    "ai_prompt": DEFAULT_AI_PROMPT,
    "ai_image_max_edge": 1024,
    "ai_image_quality": 80,
    "ai_images_per_request": 8,
    "ai_trigger": "auto",  # auto | manual
    "ai_trigger_idle_minutes": 10,
    "ai_trigger_count": 8,
    "ai_batch_enabled": False,
    "ai_url_validity_hours": 48,
    "ai_monthly_budget_usd": 5.0,
    "ai_max_attempts": 3,
    "ai_confirm_threshold": 0.85,
    # Labels
    "label_template": "a4_70x37",
    "label_custom": {"page_w": 210, "page_h": 297, "label_w": 70, "label_h": 37, "cols": 3, "rows": 8,
                     "margin_left": 0, "margin_top": 0.5, "gap_x": 0, "gap_y": 0},
    # NFC
    "nfc_write_protect": True,
    # Backup
    "backup_keep": 14,
    "backup_hour": 3,
    # Trash: days until deleted items and locations are removed for good
    "trash_days": 30,
}

# Keys whose values are encrypted at rest and never returned in clear text.
SECRET_KEYS = {"openrouter_api_key"}


def get(db: Session, key: str) -> Any:
    row = db.get(Setting, key)
    if row is None:
        return DEFAULTS.get(key)
    return row.value


def get_many(db: Session, keys: list[str] | None = None) -> dict[str, Any]:
    rows = {r.key: r.value for r in db.query(Setting).all()}
    keys = keys or list(DEFAULTS)
    return {k: rows.get(k, DEFAULTS.get(k)) for k in keys}


def set_value(db: Session, key: str, value: Any) -> None:
    if key in SECRET_KEYS:
        value = security.encrypt(value) if value else None
    row = db.get(Setting, key)
    if row is None:
        db.add(Setting(key=key, value=value))
    else:
        row.value = value


def get_secret(db: Session, key: str) -> str | None:
    row = db.get(Setting, key)
    if row is None or not row.value:
        return None
    return security.decrypt(row.value)


def public_base_url(db: Session) -> str:
    return (get(db, "base_url") or "").rstrip("/")
