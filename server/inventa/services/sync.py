"""Delta sync for the offline-first app.

Pull: every synced row carries `seq`, a global, strictly increasing number
assigned on each change (see events.py). The client asks for everything with
seq > its cursor. Deleted rows stay as tombstones (deleted_at set).

Push: the client sends operations (upsert/delete) with the `seq` it last saw
(`base_seq`) and its local change time. If the row changed on the server in
the meantime, last write wins per record; the losing version goes to the
conflict log. Each op has an id so retries after a lost response are no-ops.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import security
from ..auth import Principal
from ..models import (
    AiSuggestion,
    Item,
    Location,
    LocationType,
    Photo,
    SyncConflict,
    SyncOp,
    SyncState,
    User,
    utcnow,
)
from ..serializers import item_out, location_out, photo_out, suggestion_out, type_out, user_public
from . import inventory as inv
from . import locations as loc_svc
from . import trash

# Pull order matters only for readability; the cursor is the global seq.
ENTITIES: dict[str, tuple[type, Any]] = {
    "user": (User, user_public),
    "location_type": (LocationType, type_out),
    "location": (Location, lambda loc: location_sync_out(loc)),
    "item": (Item, item_out),
    "photo": (Photo, photo_out),
    "ai_suggestion": (AiSuggestion, suggestion_out),
}

PUSHABLE = {"location_type", "location", "item", "photo"}

FIELDS = {
    "location_type": ("name", "icon", "color", "position"),
    "location": ("name", "type_id", "parent_id", "note", "photo_id", "nfc_uid"),
    "item": ("location_id", "name", "description", "category", "quantity", "user_note", "status", "tags", "synonyms",
             "checked_out_at", "checkout_reason"),
    "photo": ("item_id", "location_id", "position"),
}

MAX_FUTURE = timedelta(minutes=5)


# --- pull -----------------------------------------------------------------------


def location_sync_out(loc: Location) -> dict:
    """Locations for the app carry the legacy per-tag NTAG password, so tags
    protected with it can be rewritten offline. Only authenticated devices ever receive this."""
    return {
        **location_out(loc),
        "nfc_password_hex": security.legacy_nfc_password(loc.tag_token).hex().upper(),
        "nfc_pack_hex": security.NFC_PACK.hex().upper(),
    }


def pull(db: Session, since: int, limit: int) -> dict:
    rows: list[tuple[int, str, Any]] = []
    for name, (model, _) in ENTITIES.items():
        for obj in db.scalars(select(model).where(model.seq > since).order_by(model.seq).limit(limit + 1)):
            rows.append((obj.seq, name, obj))
    rows.sort(key=lambda r: r[0])
    has_more = len(rows) > limit
    rows = rows[:limit]
    changes = []
    for seq, name, obj in rows:
        if obj.deleted_at is not None:
            changes.append({"entity": name, "id": obj.id, "seq": seq, "deleted": True})
        else:
            changes.append({"entity": name, "id": obj.id, "seq": seq, "deleted": False,
                            "data": ENTITIES[name][1](obj)})
    last = db.scalar(select(SyncState.last_seq))
    return {
        "changes": changes,
        "next_since": rows[-1][0] if rows else since,
        "has_more": has_more,
        "server_seq": last or 0,
        "server_time": utcnow().isoformat().replace("+00:00", "Z"),
    }


# --- push -----------------------------------------------------------------------


class Rejected(Exception):
    pass


@dataclass
class Op:
    op_id: str
    entity: str
    op: str  # upsert | delete
    id: str
    data: dict
    base_seq: int | None
    client_updated_at: datetime | None


def _parse_time(value: str | None) -> datetime | None:
    if not value:
        return None
    try:
        t = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return None
    if t.tzinfo is None:
        t = t.replace(tzinfo=UTC)
    return min(t, utcnow() + MAX_FUTURE)


def parse_op(raw: dict) -> Op:
    return Op(
        op_id=str(raw.get("op_id") or "")[:64],
        entity=str(raw.get("entity") or ""),
        op=str(raw.get("op") or "upsert"),
        id=str(raw.get("id") or ""),
        data=raw.get("data") or {},
        base_seq=raw.get("base_seq"),
        client_updated_at=_parse_time(raw.get("client_updated_at")),
    )


def _snapshot(entity: str, obj) -> dict:
    return ENTITIES[entity][1](obj)


def _clean(entity: str, data: dict) -> dict:
    return {k: v for k, v in data.items() if k in FIELDS[entity]}


def _resolve_location_id(db: Session, location_id: str | None) -> str | None:
    """Items or locations pushed into a location deleted meanwhile land in its nearest live ancestor."""
    seen = set()
    while location_id and location_id not in seen:
        seen.add(location_id)
        loc = db.get(Location, location_id)
        if loc is None:
            raise Rejected(f"Unbekannter Ort {location_id}.")
        if loc.deleted_at is None:
            return loc.id
        location_id = loc.parent_id
    return None


def _previous_location(db: Session, location_id) -> str | None:
    """Like _resolve_location_id, but an unknown place only loses the place, not the whole item."""
    if not location_id:
        return None
    try:
        return _resolve_location_id(db, str(location_id))
    except Rejected:
        return None


def _apply_upsert(db: Session, p: Principal, op: Op, obj) -> Any:
    uid = p.user.id
    data = _clean(op.entity, op.data)

    if op.entity == "location_type":
        if not p.is_admin:
            raise Rejected("Nur Administratoren dürfen Ort-Typen ändern.")
        if obj is None:
            obj = LocationType(id=op.id, created_by=uid, name=data.get("name") or "Typ")
            db.add(obj)
        for k, v in data.items():
            if v is not None:
                setattr(obj, k, v)
        obj.updated_by = uid
        obj.deleted_at = None
        return obj

    if op.entity == "location":
        if "parent_id" in data:
            data["parent_id"] = _resolve_location_id(db, data["parent_id"])
        if "type_id" in data and data["type_id"]:
            t = db.get(LocationType, data["type_id"])
            if t is None or t.deleted_at:
                data["type_id"] = None
        if obj is None:
            token = op.data.get("tag_token")
            if token is not None and (not security.is_base62(token) or not 16 <= len(token) <= 32):
                raise Rejected("Ungültiger Tag-Token.")
            return inv.create_location(db, uid, {**data, "id": op.id, "tag_token": token})
        if obj.deleted_at is not None:
            # Edited offline while trashed on the server: bring it back like a restore from the trash
            # (contents moved up on delete return), then apply the client's fields on top.
            trash.restore_location(db, uid, obj)
        if "parent_id" in data and data["parent_id"] != obj.parent_id:
            try:
                loc_svc.check_parent(db, obj.id, data["parent_id"])
            except loc_svc.CycleError:
                data.pop("parent_id")  # keep the server's parent, apply the rest
        nfc = data.pop("nfc_uid", obj.nfc_uid)
        inv.update_location(db, uid, obj, data)
        if nfc != obj.nfc_uid:
            if nfc:
                for other in db.scalars(select(Location).where(Location.nfc_uid == nfc, Location.id != obj.id)):
                    other.nfc_uid = None
            obj.nfc_uid = nfc
        return obj

    if op.entity == "item":
        # Status is server-owned (AI pipeline); clients may only confirm.
        if data.get("status") != "confirmed":
            data.pop("status", None)
        if "location_id" in data:
            data["location_id"] = _resolve_location_id(db, data["location_id"])
        checkout = "checked_out_at" in data
        out_at = _parse_time(data.pop("checked_out_at", None))
        reason = data.pop("checkout_reason", None)
        target = None
        if obj is not None and obj.deleted_at is not None:
            # Edited offline while trashed on the server: restore it together with its photos,
            # then apply the client's fields on top.
            trash.restore_item(db, uid, obj)
        if checkout and obj is not None:
            # The server moves the item out of / back into its location itself.
            target = data.pop("location_id", None)
        elif obj is not None and obj.checked_out_at is not None:
            # Plain edit of a taken-out item: the app always sends location_id along, but only a
            # status change (checked_out_at in the op) may put the item back.
            data.pop("location_id", None)
        if obj is None:
            if checkout and out_at is not None and not data.get("location_id"):
                # Created and taken out offline in one op: the app sends where it was taken from.
                data["location_id"] = _previous_location(db, op.data.get("previous_location_id"))
            obj = inv.create_item(db, uid, {**data, "id": op.id})
        else:
            inv.update_item(db, uid, obj, data)
        if checkout and out_at is not None:
            inv.checkout_item(db, uid, obj, reason if reason is not None else obj.checkout_reason, at=out_at)
        elif checkout and obj.checked_out_at is not None:
            # Back in: location_id in the same op says where to; none = where it was before.
            inv.checkin_item(db, uid, obj, target, move=target is not None)
        elif checkout and out_at is None and target is not None and target != obj.location_id:
            inv.move_item(db, uid, obj, target)  # already back in on the server: still honour the place
        return obj

    if op.entity == "photo":
        if obj is None:
            item_id, location_id = data.get("item_id"), data.get("location_id")
            if not item_id and not location_id:
                raise Rejected("Foto ohne Gegenstand oder Ort.")
            if item_id and db.get(Item, item_id) is None:
                raise Rejected(f"Unbekannter Gegenstand {item_id}.")
            if location_id and db.get(Location, location_id) is None:
                raise Rejected(f"Unbekannter Ort {location_id}.")
            obj = Photo(id=op.id, item_id=item_id, location_id=location_id, position=int(data.get("position") or 0),
                        sha256=op.data.get("sha256"), created_by=uid, updated_by=uid)
            db.add(obj)
            if location_id and not item_id:
                loc = db.get(Location, location_id)
                loc.photo_id = obj.id
                loc.updated_by = uid
            return obj
        if "position" in data and data["position"] is not None:
            obj.position = int(data["position"])
        obj.updated_by = uid
        return obj

    raise Rejected(f"Unbekannter Typ {op.entity}.")


def _apply_delete(db: Session, p: Principal, op: Op, obj) -> Any:
    if obj is None or obj.deleted_at is not None:
        return obj
    uid = p.user.id
    if op.entity == "location":
        inv.delete_location(db, uid, obj)
    elif op.entity == "item":
        inv.delete_item(db, uid, obj)
    elif op.entity == "location_type":
        if not p.is_admin:
            raise Rejected("Nur Administratoren dürfen Ort-Typen löschen.")
        for loc in db.scalars(select(Location).where(Location.type_id == obj.id)):
            loc.type_id = None
        obj.deleted_at = utcnow()
    else:
        obj.deleted_at = utcnow()
    obj.updated_by = uid
    return obj


def _client_version(op: Op) -> dict:
    return {"op": op.op, **op.data, "client_updated_at": op.client_updated_at.isoformat() if op.client_updated_at else None}


def apply_op(db: Session, p: Principal, op: Op) -> dict:
    if op.entity not in PUSHABLE:
        raise Rejected(f"{op.entity} kann nicht geändert werden.")
    if op.op not in ("upsert", "delete"):
        raise Rejected(f"Unbekannte Operation {op.op}.")
    model = ENTITIES[op.entity][0]
    obj = db.get(model, op.id)
    status = "applied"

    concurrent = obj is not None and op.base_seq is not None and obj.seq != op.base_seq
    if obj is not None and op.base_seq is None and op.op == "upsert":
        # Client believes it is creating, but the row exists: treat as concurrent.
        concurrent = True
    if concurrent:
        server_time = obj.updated_at
        client_time = op.client_updated_at or utcnow()
        server_snapshot = _snapshot(op.entity, obj)
        if client_time >= server_time:
            status = "conflict_client_won"
            lost, winner = server_snapshot, "client"
        else:
            status = "conflict_server_won"
            lost, winner = _client_version(op), "server"
        db.add(
            SyncConflict(
                entity_type=op.entity, entity_id=op.id, winner=winner, lost_data=lost,
                kept_data=server_snapshot if winner == "server" else _client_version(op),
                user_id=p.user.id, device_id=p.device.id if p.device else None,
            )
        )
        if winner == "server":
            return {"status": status, "entity": op.entity, "id": op.id, "seq": obj.seq, "data": server_snapshot}

    db.info["keep_updated_at"] = True
    obj = _apply_upsert(db, p, op, obj) if op.op == "upsert" else _apply_delete(db, p, op, obj)
    if obj is not None and op.client_updated_at is not None:
        obj.updated_at = op.client_updated_at
    elif obj is not None:
        obj.updated_at = utcnow()
    db.flush()
    db.info.pop("keep_updated_at", None)
    if obj is None:
        return {"status": status, "entity": op.entity, "id": op.id, "seq": None, "data": None}
    return {"status": status, "entity": op.entity, "id": op.id, "seq": obj.seq,
            "data": None if obj.deleted_at else _snapshot(op.entity, obj), "deleted": obj.deleted_at is not None}


def push(db: Session, p: Principal, raw_ops: list[dict]) -> list[dict]:
    """Apply ops in order; each op commits on its own so one bad op cannot block the rest."""
    results = []
    device_id = p.device.id if p.device else None
    for raw in raw_ops:
        op = parse_op(raw)
        if not op.op_id or not op.id or not op.entity:
            results.append({"op_id": op.op_id, "status": "rejected", "error": "op_id, entity und id sind Pflicht."})
            continue
        done = db.get(SyncOp, op.op_id)
        if done is not None:
            results.append({**done.result, "op_id": op.op_id, "replayed": True})
            continue
        try:
            result = apply_op(db, p, op)
        except Rejected as e:
            db.rollback()
            result = {"status": "rejected", "entity": op.entity, "id": op.id, "error": str(e)}
        except Exception as e:  # noqa: BLE001 - HTTPException from services and the like
            db.rollback()
            detail = getattr(e, "detail", None) or "Interner Fehler."
            result = {"status": "rejected", "entity": op.entity, "id": op.id, "error": str(detail)}
        db.add(SyncOp(op_id=op.op_id, device_id=device_id, result=result))
        db.commit()
        results.append({**result, "op_id": op.op_id})
    return results


def prune_ops(db: Session, days: int = 30) -> None:
    cutoff = utcnow() - timedelta(days=days)
    db.query(SyncOp).filter(SyncOp.created_at < cutoff).delete()
    db.commit()
