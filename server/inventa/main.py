"""FastAPI application."""

from __future__ import annotations

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import FileResponse, JSONResponse
from sqlalchemy import func, select

from . import auth, config, events, migrate, security  # noqa: F401 - events registers hooks
from . import settings_store as st
from .db import WriteSession, init_engine
from .models import LocationType
from .routers import admin, ai, auth_routes, backups, items, labels, locations, oidc_routes, photos, sync, tags, trash
from .worker import scheduler

log = logging.getLogger("inventa")


def seed_defaults() -> None:
    with WriteSession() as db:
        if not db.scalar(select(func.count()).select_from(LocationType)):
            for i, (name, icon, color) in enumerate(st.DEFAULT_LOCATION_TYPES):
                db.add(LocationType(name=name, icon=icon, color=color, position=i))
            db.commit()


def bootstrap() -> None:
    """Everything needed before serving requests. Idempotent."""
    config.data_dir().mkdir(parents=True, exist_ok=True)
    config.photos_dir().mkdir(parents=True, exist_ok=True)
    security.ensure_secret()
    init_engine()
    migrate.upgrade()
    seed_defaults()
    from .services.ai import pipeline

    pipeline.fail_interrupted_jobs()


def nightly_backup() -> None:
    """Runs every few minutes; creates one backup per day at the configured hour."""
    from datetime import datetime, timedelta

    from .db import SessionLocal
    from .services import backup

    with SessionLocal() as db:
        hour = int(st.get(db, "backup_hour"))
        keep = int(st.get(db, "backup_keep"))
    now = datetime.now().astimezone()
    last = backup.last_backup_time()
    if now.hour == hour and (last is None or now - last > timedelta(hours=20)):
        backup.create_backup()
        backup.prune(keep)
    backup.cleanup_tmp()


def housekeeping() -> None:
    from .db import WriteSession
    from .models import AuthSession, utcnow
    from .services import sync

    with WriteSession() as db:
        sync.prune_ops(db)
        db.query(AuthSession).filter(AuthSession.expires_at < utcnow()).delete()
        from datetime import timedelta

        from .models import AiImageToken

        db.query(AiImageToken).filter(AiImageToken.expires_at < utcnow() - timedelta(days=7)).delete()
        # Trash: items and locations deleted longer ago than the retention period go for good.
        from .services import trash

        trash.purge_expired(db)
        # Files of photos deleted more than 30 days ago (rows stay as sync tombstones). Photos of
        # items in the trash stay until the item is purged, so a restore brings them back.
        from sqlalchemy import or_

        from .models import Item, Photo
        from .services import images

        cutoff = utcnow() - timedelta(days=30)
        in_trash = db.query(Item.id).filter(Item.deleted_at.is_not(None))
        for photo in db.query(Photo).filter(Photo.deleted_at.is_not(None), Photo.deleted_at < cutoff,
                                            Photo.original_path.is_not(None),
                                            or_(Photo.item_id.is_(None), Photo.item_id.not_in(in_trash))):
            images.delete_files(photo.original_path, photo.thumb_path, photo.ai_path)
            photo.original_path = photo.thumb_path = photo.ai_path = None
        db.commit()


def ai_tick() -> None:
    from .services.ai import pipeline

    pipeline.scheduler_tick()


def register_jobs() -> None:
    scheduler.add("device_seen", auth.flush_device_seen, interval_s=60)
    scheduler.add("backup", nightly_backup, interval_s=600, initial_delay_s=60)
    scheduler.add("housekeeping", housekeeping, interval_s=6 * 3600, initial_delay_s=120)
    scheduler.add("ai", ai_tick, interval_s=60, initial_delay_s=30)


@asynccontextmanager
async def lifespan(app: FastAPI):
    bootstrap()
    register_jobs()
    scheduler.start()
    try:
        yield
    finally:
        await scheduler.stop()
        auth.flush_device_seen()


def create_app(run_lifespan: bool = True) -> FastAPI:
    logging.getLogger("httpx").setLevel(logging.WARNING)
    app = FastAPI(
        title="Inventa",
        version=config.VERSION,
        lifespan=lifespan if run_lifespan else None,
        docs_url=None,
        redoc_url=None,
        openapi_url="/api/openapi.json",
    )

    @app.exception_handler(RequestValidationError)
    async def _validation(_: Request, exc: RequestValidationError):
        first = exc.errors()[0] if exc.errors() else {}
        where = ".".join(str(x) for x in first.get("loc", [])[1:])
        msg = f"Ungültige Eingabe ({where}): {first.get('msg', '')}" if where else "Ungültige Eingabe."
        return JSONResponse({"detail": msg, "errors": jsonable(exc.errors())}, status_code=422)

    @app.exception_handler(Exception)
    async def _unhandled(_: Request, exc: Exception):
        log.exception("Unhandled error", exc_info=exc)
        return JSONResponse({"detail": "Interner Fehler. Details stehen im Server-Log."}, status_code=500)

    @app.get("/api/health")
    def health():
        return {"ok": True, "version": config.VERSION}

    for r in (auth_routes, oidc_routes, locations, items, photos, admin, tags, labels, backups, sync, ai, trash):
        app.include_router(r.router)
    app.include_router(ai.public)

    mount_spa(app)
    return app


def jsonable(errors: list) -> list:
    return [{"loc": list(e.get("loc", [])), "msg": e.get("msg", ""), "type": e.get("type", "")} for e in errors]


def mount_spa(app: FastAPI) -> None:
    """Serve the built web UI; unknown non-API paths get index.html."""
    static = config.static_dir()

    @app.get("/{path:path}", include_in_schema=False)
    def spa(path: str):
        if path.startswith("api/"):
            raise HTTPException(404, "Nicht gefunden.")
        index = static / "index.html"
        if path:
            candidate = (static / path).resolve()
            if candidate.is_file() and static.resolve() in candidate.parents:
                cache = "public, max-age=31536000, immutable" if path.startswith("assets/") else "no-cache"
                return FileResponse(candidate, headers={"Cache-Control": cache})
        if not index.exists():
            return JSONResponse({"detail": "Web-UI nicht gebaut."}, status_code=404)
        return FileResponse(index, headers={"Cache-Control": "no-cache"})


app = create_app()
