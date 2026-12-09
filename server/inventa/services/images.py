"""Photo storage: original, thumbnail and the downscaled AI version."""

from __future__ import annotations

import hashlib
import io
import os
from pathlib import Path

from PIL import Image, ImageOps

from .. import config

THUMB_EDGE = 400
Image.MAX_IMAGE_PIXELS = 80_000_000


class InvalidImage(ValueError):
    pass


def _rel(photo_id: str, suffix: str) -> str:
    return f"{photo_id[-2:]}/{photo_id}{suffix}"


def abs_path(rel: str) -> Path:
    return config.photos_dir() / rel


def _write_atomic(rel: str, data: bytes) -> None:
    target = abs_path(rel)
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp = target.with_suffix(target.suffix + ".tmp")
    tmp.write_bytes(data)
    os.replace(tmp, target)


def _open(data: bytes) -> Image.Image:
    try:
        img = Image.open(io.BytesIO(data))
        img.load()
    except Exception as e:  # noqa: BLE001 - Pillow raises many types
        raise InvalidImage("Die Datei ist kein lesbares Bild.") from e
    img = ImageOps.exif_transpose(img)
    if img.mode not in ("RGB", "L"):
        img = img.convert("RGB")
    return img


def _jpeg(img: Image.Image, edge: int, quality: int) -> bytes:
    copy = img.copy()
    copy.thumbnail((edge, edge), Image.Resampling.LANCZOS)
    out = io.BytesIO()
    copy.save(out, "JPEG", quality=quality, optimize=True, progressive=True)
    return out.getvalue()


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def store(photo_id: str, data: bytes, ai_edge: int, ai_quality: int) -> dict:
    """Validate and store an upload. Returns metadata for the Photo row."""
    digest = sha256(data)  # of the uploaded bytes, so clients can compare
    size = len(data)
    img = _open(data)
    ext = {"JPEG": ".jpg", "PNG": ".png", "WEBP": ".webp"}.get(Image.open(io.BytesIO(data)).format or "", None)
    original_rel = _rel(photo_id, ext or ".jpg")
    if ext is None:
        # Unknown container (e.g. HEIC via plugin): normalise to JPEG.
        data = _jpeg(img, max(img.size), 92)
    _write_atomic(original_rel, data)
    thumb_rel = _rel(photo_id, "_thumb.jpg")
    _write_atomic(thumb_rel, _jpeg(img, THUMB_EDGE, 80))
    ai_rel = _rel(photo_id, "_ai.jpg")
    _write_atomic(ai_rel, _jpeg(img, ai_edge, ai_quality))
    return {
        "sha256": digest,
        "width": img.width,
        "height": img.height,
        "size_bytes": size,
        "original_path": original_rel,
        "thumb_path": thumb_rel,
        "ai_path": ai_rel,
    }


def regenerate_ai_version(original_rel: str, ai_rel: str, ai_edge: int, ai_quality: int) -> None:
    img = _open(abs_path(original_rel).read_bytes())
    _write_atomic(ai_rel, _jpeg(img, ai_edge, ai_quality))


def delete_files(*rels: str | None) -> None:
    for rel in rels:
        if rel:
            abs_path(rel).unlink(missing_ok=True)
