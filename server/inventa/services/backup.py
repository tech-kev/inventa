"""Consistent SQLite backups and full ZIP export."""

from __future__ import annotations

import logging
import os
import re
import sqlite3
import tempfile
import zipfile
from datetime import UTC, datetime
from pathlib import Path

from .. import config

log = logging.getLogger("inventa.backup")
NAME_RE = re.compile(r"^inventa-\d{8}-\d{6}\.db$")


def _snapshot(target: Path) -> None:
    """Online backup API: consistent even while the app keeps writing."""
    src = sqlite3.connect(config.db_path())
    try:
        dst = sqlite3.connect(target)
        try:
            src.backup(dst)
        finally:
            dst.close()
    finally:
        src.close()


def create_backup() -> Path:
    config.backups_dir().mkdir(parents=True, exist_ok=True)
    name = f"inventa-{datetime.now(UTC).strftime('%Y%m%d-%H%M%S')}.db"
    target = config.backups_dir() / name
    tmp = target.with_suffix(".tmp")
    _snapshot(tmp)
    os.replace(tmp, target)
    log.info("Backup written: %s", name)
    return target


def list_backups() -> list[dict]:
    d = config.backups_dir()
    if not d.exists():
        return []
    out = []
    for p in sorted(d.iterdir(), reverse=True):
        if NAME_RE.match(p.name):
            st = p.stat()
            out.append({"name": p.name, "size_bytes": st.st_size,
                        "created_at": datetime.fromtimestamp(st.st_mtime, UTC).isoformat().replace("+00:00", "Z")})
    return out


def backup_path(name: str) -> Path | None:
    if not NAME_RE.match(name):
        return None
    p = config.backups_dir() / name
    return p if p.exists() else None


def prune(keep: int) -> int:
    removed = 0
    for b in list_backups()[keep:]:
        (config.backups_dir() / b["name"]).unlink(missing_ok=True)
        removed += 1
    return removed


def last_backup_time() -> datetime | None:
    items = list_backups()
    if not items:
        return None
    return datetime.fromisoformat(items[0]["created_at"].replace("Z", "+00:00"))


def export_zip() -> Path:
    """DB snapshot + all photos + secret.key into a temporary ZIP (caller deletes it)."""
    tmp_dir = config.data_dir() / "tmp"
    tmp_dir.mkdir(parents=True, exist_ok=True)
    fd, zpath = tempfile.mkstemp(prefix="export-", suffix=".zip", dir=tmp_dir)
    os.close(fd)
    db_tmp = Path(zpath).with_suffix(".db")
    try:
        _snapshot(db_tmp)
        with zipfile.ZipFile(zpath, "w", compression=zipfile.ZIP_STORED, allowZip64=True) as z:
            z.write(db_tmp, "inventa.db", compress_type=zipfile.ZIP_DEFLATED)
            if config.secret_path().exists():
                z.write(config.secret_path(), "secret.key")
            photos = config.photos_dir()
            if photos.exists():
                for p in photos.rglob("*"):
                    if p.is_file() and not p.name.endswith(".tmp"):
                        z.write(p, f"photos/{p.relative_to(photos).as_posix()}")
    finally:
        db_tmp.unlink(missing_ok=True)
    return Path(zpath)


def cleanup_tmp(max_age_s: int = 3600) -> None:
    tmp_dir = config.data_dir() / "tmp"
    if not tmp_dir.exists():
        return
    now = datetime.now().timestamp()
    for p in tmp_dir.iterdir():
        if now - p.stat().st_mtime > max_age_s:
            p.unlink(missing_ok=True)
