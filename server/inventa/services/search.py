"""Full-text search over items (SQLite FTS5, trigram tokenizer).

The trigram tokenizer finds substrings, which matters for German compounds:
"lade" finds "Akkuladegerät". Terms shorter than three characters fall back
to LIKE on the indexed columns.
"""

from __future__ import annotations

import re

from sqlalchemy import select, text
from sqlalchemy.orm import Session

from ..models import Item, Location
from . import locations as loc_svc

FTS_COLUMNS = ("name", "description", "category", "tags", "synonyms", "note", "path")

CREATE_FTS_SQL = (
    "CREATE VIRTUAL TABLE IF NOT EXISTS items_fts USING fts5("
    "item_id UNINDEXED, name, description, category, tags, synonyms, note, path, "
    "tokenize = 'trigram remove_diacritics 1')"
)


def _row_for(db: Session, item: Item) -> dict:
    loc = db.get(Location, item.location_id) if item.location_id else None
    return {
        "item_id": item.id,
        "name": item.name or "",
        "description": item.description or "",
        "category": item.category or "",
        "tags": " ".join(t.name for t in item.tags),
        "synonyms": " ".join(item.synonyms or []),
        "note": item.user_note or "",
        "path": loc_svc.path_text(db, loc),
    }


def reindex(db: Session, item_ids: set[str], location_ids: set[str]) -> None:
    ids = set(item_ids)
    if location_ids:
        subtree = loc_svc.descendant_ids(db, set(location_ids), include_deleted=True)
        ids |= set(db.scalars(select(Item.id).where(Item.location_id.in_(subtree))))
    for item_id in ids:
        db.execute(text("DELETE FROM items_fts WHERE item_id = :id"), {"id": item_id})
        item = db.get(Item, item_id)
        if item is None or item.deleted_at is not None:
            continue
        db.execute(
            text(
                "INSERT INTO items_fts (item_id, name, description, category, tags, synonyms, note, path) "
                "VALUES (:item_id, :name, :description, :category, :tags, :synonyms, :note, :path)"
            ),
            _row_for(db, item),
        )


def rebuild_all(db: Session) -> None:
    db.execute(text("DELETE FROM items_fts"))
    ids = set(db.scalars(select(Item.id).where(Item.deleted_at.is_(None))))
    reindex(db, ids, set())


_TOKEN = re.compile(r"[\w\-\.]+", re.UNICODE)


def _terms(query: str) -> list[str]:
    return [t for t in _TOKEN.findall(query.lower()) if t]


def search_items(db: Session, query: str, limit: int = 50, location_ids: set[str] | None = None) -> list[str]:
    """Return matching item ids, best match first."""
    terms = _terms(query)
    if not terms:
        return []
    long_terms = [t for t in terms if len(t) >= 3]
    short_terms = [t for t in terms if len(t) < 3]
    params: dict = {"limit": limit}
    where = []
    if long_terms:
        match = " AND ".join('"' + t.replace('"', '""') + '"' for t in long_terms)
        params["match"] = match
        where.append("items_fts MATCH :match")
    for i, t in enumerate(short_terms):
        params[f"s{i}"] = f"%{t}%"
        where.append(
            "(" + " OR ".join(f"{c} LIKE :s{i}" for c in FTS_COLUMNS) + ")"
        )
    order = "bm25(items_fts, 10.0, 2.0, 3.0, 5.0, 5.0, 4.0, 1.0)" if long_terms else "rowid DESC"
    sql = f"SELECT item_id FROM items_fts WHERE {' AND '.join(where)} ORDER BY {order} LIMIT :limit"
    ids = list(db.execute(text(sql), params).scalars())
    if location_ids is not None:
        allowed = set(
            db.scalars(select(Item.id).where(Item.id.in_(ids), Item.location_id.in_(location_ids)))
        )
        ids = [i for i in ids if i in allowed]
    return ids


_NUMBER = re.compile(r"^#?0*(\d+)$")


def search_locations(db: Session, query: str, limit: int = 20) -> list[Location]:
    q = query.strip()
    if not q:
        return []
    m = _NUMBER.match(q)
    stmt = select(Location).where(Location.deleted_at.is_(None))
    if m:
        number = int(m.group(1))
        exact = db.scalar(stmt.where(Location.number == number))
        rest = db.scalars(stmt.where(Location.name.ilike(f"%{q}%")).limit(limit)).all()
        return ([exact] if exact else []) + [r for r in rest if not exact or r.id != exact.id]
    return list(db.scalars(stmt.where(Location.name.ilike(f"%{q}%")).order_by(Location.number).limit(limit)))
