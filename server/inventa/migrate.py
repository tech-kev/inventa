"""Run Alembic migrations programmatically at startup."""

from pathlib import Path

from alembic import command
from alembic.config import Config

from .db import engine


def alembic_config() -> Config:
    return Config(str(Path(__file__).parent / "alembic.ini"))


def upgrade() -> None:
    cfg = alembic_config()
    with engine().begin() as conn:
        cfg.attributes["connection"] = conn
        command.upgrade(cfg, "head")
