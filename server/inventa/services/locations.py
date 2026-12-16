"""Location tree helpers."""

from __future__ import annotations

from sqlalchemy import text
from sqlalchemy.orm import Session

from .. import security
from ..models import Location


class CycleError(ValueError):
    pass


def format_number(number: int | None) -> str:
    return f"#{number:03d}" if number is not None else "#neu"


def label(loc: Location) -> str:
    return f"{format_number(loc.number)} {loc.name}".strip()


def next_number(db: Session) -> int:
    """Next location number. Monotonic: numbers of purged locations are never handed out again,
    their printed labels may still exist. MAX() keeps it correct after restoring an older backup."""
    return db.connection().execute(
        text(
            "UPDATE sync_state SET last_location_number = "
            "MAX(last_location_number, (SELECT COALESCE(MAX(number), 0) FROM locations)) + 1 "
            "WHERE id = 1 RETURNING last_location_number"
        )
    ).scalar_one()


def new_tag_token() -> str:
    return security.base62_token(128)


def ancestors(db: Session, loc: Location) -> list[Location]:
    """Root first, excluding `loc` itself."""
    chain: list[Location] = []
    seen = {loc.id}
    cur = loc
    while cur.parent_id and cur.parent_id not in seen:
        parent = db.get(Location, cur.parent_id)
        if parent is None:
            break
        chain.append(parent)
        seen.add(parent.id)
        cur = parent
    return list(reversed(chain))


def path(db: Session, loc: Location | None) -> list[Location]:
    if loc is None:
        return []
    return ancestors(db, loc) + [loc]


def path_text(db: Session, loc: Location | None) -> str:
    """'Keller > Regal 2 > #012 Elektro' – rooms and furniture by name, the leaf with number."""
    parts = []
    chain = path(db, loc)
    for i, p in enumerate(chain):
        parts.append(label(p) if i == len(chain) - 1 or not p.name else p.name)
    return " > ".join(parts)


def descendant_ids(db: Session, root_ids: set[str], include_deleted: bool = False) -> set[str]:
    if not root_ids:
        return set()
    placeholders = ",".join(f":r{i}" for i in range(len(root_ids)))
    params = {f"r{i}": v for i, v in enumerate(root_ids)}
    deleted = "" if include_deleted else "AND l.deleted_at IS NULL"
    rows = db.execute(
        text(
            f"""
            WITH RECURSIVE sub(id) AS (
                SELECT id FROM locations WHERE id IN ({placeholders})
                UNION
                SELECT l.id FROM locations l JOIN sub ON l.parent_id = sub.id WHERE 1=1 {deleted}
            ) SELECT id FROM sub
            """
        ),
        params,
    ).scalars()
    return set(rows)


def check_parent(db: Session, loc_id: str, new_parent_id: str | None) -> None:
    """Raise CycleError if `new_parent_id` is `loc_id` or one of its descendants."""
    if new_parent_id is None:
        return
    if new_parent_id == loc_id:
        raise CycleError("Ein Ort kann nicht in sich selbst liegen.")
    if new_parent_id in descendant_ids(db, {loc_id}, include_deleted=True):
        raise CycleError("Ein Ort kann nicht in einen seiner Unterorte verschoben werden.")
