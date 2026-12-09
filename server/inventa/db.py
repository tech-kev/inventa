"""Engine, session factory and the sync sequence counter."""

from __future__ import annotations

from collections.abc import Iterator

from fastapi import Request
from sqlalchemy import create_engine, event, text
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session, sessionmaker

from . import config

_engine: Engine | None = None
_write_engine: Engine | None = None
SessionLocal = sessionmaker(autoflush=True, expire_on_commit=False)
WriteSession = sessionmaker(autoflush=True, expire_on_commit=False)


def _on_connect(dbapi_conn, _record):
    # Let SQLAlchemy's "begin" event emit BEGIN so we can choose IMMEDIATE.
    dbapi_conn.isolation_level = None
    cur = dbapi_conn.cursor()
    cur.execute("PRAGMA journal_mode=WAL")
    cur.execute("PRAGMA synchronous=NORMAL")
    cur.execute("PRAGMA foreign_keys=ON")
    cur.execute("PRAGMA busy_timeout=15000")
    cur.close()


def _on_begin(conn):
    # Write transactions take the lock up front. This avoids SQLITE_BUSY_SNAPSHOT
    # on read->write upgrades and makes sync sequence numbers commit in order.
    if conn.get_execution_options().get("immediate"):
        conn.exec_driver_sql("BEGIN IMMEDIATE")
    else:
        conn.exec_driver_sql("BEGIN")


def init_engine(url: str | None = None) -> Engine:
    global _engine, _write_engine
    if _engine is not None:
        _engine.dispose()
    config.data_dir().mkdir(parents=True, exist_ok=True)
    url = url or f"sqlite:///{config.db_path()}"
    _engine = create_engine(url, connect_args={"check_same_thread": False, "timeout": 15})
    event.listen(_engine, "connect", _on_connect)
    event.listen(_engine, "begin", _on_begin)
    _write_engine = _engine.execution_options(immediate=True)
    SessionLocal.configure(bind=_engine)
    WriteSession.configure(bind=_write_engine)
    return _engine


def engine() -> Engine:
    assert _engine is not None, "init_engine() not called"
    return _engine


def get_db(request: Request) -> Iterator[Session]:
    """Read-only methods get a deferred transaction, everything else an immediate one."""
    factory = SessionLocal if request.method in ("GET", "HEAD", "OPTIONS") else WriteSession
    db = factory()
    try:
        yield db
    finally:
        db.close()


def next_seq(session: Session) -> int:
    """Allocate the next global sync sequence number."""
    return session.connection().execute(
        text("UPDATE sync_state SET last_seq = last_seq + 1 WHERE id = 1 RETURNING last_seq")
    ).scalar_one()
