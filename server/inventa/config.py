"""Process-level configuration.

Everything functional lives in the database (see settings_store). The only
process-level value is the data directory, which is fixed to /data inside the
container. INVENTA_DATA_DIR exists solely for local development and tests.
"""

import os
from pathlib import Path

# Bump together with the release tag (vX.Y.Z). INVENTA_VERSION overrides it, e.g. from a CI build.
VERSION = os.environ.get("INVENTA_VERSION") or "0.5.3"


def data_dir() -> Path:
    return Path(os.environ.get("INVENTA_DATA_DIR", "/data"))


def db_path() -> Path:
    return data_dir() / "inventa.db"


def photos_dir() -> Path:
    return data_dir() / "photos"


def backups_dir() -> Path:
    return data_dir() / "backups"


def secret_path() -> Path:
    return data_dir() / "secret.key"


def static_dir() -> Path:
    """Built web UI. Overridable for development."""
    env = os.environ.get("INVENTA_STATIC_DIR")
    if env:
        return Path(env)
    return Path(__file__).resolve().parent / "static"
