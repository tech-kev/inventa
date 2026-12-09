"""Backups and full export (admin)."""

from __future__ import annotations

from fastapi import APIRouter, BackgroundTasks, Depends, HTTPException
from fastapi.responses import FileResponse

from .. import auth
from ..services import backup

router = APIRouter(prefix="/api/admin/backups", tags=["backups"])


@router.get("")
def list_backups(_: auth.Principal = Depends(auth.admin)):
    return backup.list_backups()


@router.post("")
def create_backup(_: auth.Principal = Depends(auth.admin)):
    path = backup.create_backup()
    return {"name": path.name}


@router.get("/export")
def export(background: BackgroundTasks, _: auth.Principal = Depends(auth.admin)):
    path = backup.export_zip()
    background.add_task(path.unlink, missing_ok=True)
    return FileResponse(path, media_type="application/zip", filename="inventa-export.zip")


@router.get("/{name}")
def download(name: str, _: auth.Principal = Depends(auth.admin)):
    path = backup.backup_path(name)
    if path is None:
        raise HTTPException(404, "Backup nicht gefunden.")
    return FileResponse(path, media_type="application/vnd.sqlite3", filename=name)


@router.delete("/{name}")
def delete(name: str, _: auth.Principal = Depends(auth.admin)):
    path = backup.backup_path(name)
    if path is None:
        raise HTTPException(404, "Backup nicht gefunden.")
    path.unlink()
    return {"ok": True}
