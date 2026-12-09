"""Session hooks: sync sequence numbers and search index maintenance.

Every change to a synced row gets a fresh global sequence number, no matter
which code path made it (web, sync push, AI worker). The FTS index is updated
in the same transaction right before commit.
"""

from __future__ import annotations

from sqlalchemy import event
from sqlalchemy.orm import Session

from .db import next_seq
from .models import Item, Location, SyncMixin, new_id, utcnow


def _is_changed(session: Session, obj) -> bool:
    return session.is_modified(obj, include_collections=True)


@event.listens_for(Session, "before_flush")
def _assign_seq(session: Session, _ctx, _instances):
    if session.info.get("skip_seq"):
        return
    dirty_items: set = session.info.setdefault("fts_items", set())
    dirty_locations: set = session.info.setdefault("fts_locations", set())
    for obj in list(session.new) + [o for o in session.dirty if _is_changed(session, o)]:
        if not isinstance(obj, SyncMixin):
            continue
        if getattr(obj, "id", None) is None:
            obj.id = new_id()
        obj.seq = next_seq(session)
        if obj not in session.new and not session.info.get("keep_updated_at"):
            obj.updated_at = utcnow()
        if isinstance(obj, Item):
            dirty_items.add(obj.id)
        elif isinstance(obj, Location):
            dirty_locations.add(obj.id)


@event.listens_for(Session, "before_commit")
def _update_fts(session: Session):
    session.flush()
    items = session.info.pop("fts_items", set())
    locations = session.info.pop("fts_locations", set())
    if not items and not locations:
        return
    from .services import search

    search.reindex(session, items, locations)


@event.listens_for(Session, "after_rollback")
def _clear(session: Session):
    session.info.pop("fts_items", None)
    session.info.pop("fts_locations", None)
