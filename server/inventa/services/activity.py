"""Activity log."""

from __future__ import annotations

from sqlalchemy.orm import Session

from ..models import ActivityLog

ACTIONS = {
    "created": "angelegt",
    "updated": "geändert",
    "moved": "verschoben",
    "confirmed": "bestätigt",
    "deleted": "gelöscht",
    "restored": "wiederhergestellt",
    "photo_added": "Foto hinzugefügt",
    "tag_written": "Tag beschrieben",
    "ai_suggested": "KI-Vorschlag",
    "checked_out": "entnommen",
    "checked_in": "eingelagert",
}


def log(
    db: Session,
    user_id: str | None,
    action: str,
    entity_type: str,
    entity_id: str,
    summary: str = "",
    data: dict | None = None,
) -> None:
    db.add(
        ActivityLog(
            user_id=user_id,
            action=action,
            entity_type=entity_type,
            entity_id=entity_id,
            summary=summary[:500],
            data=data,
        )
    )
