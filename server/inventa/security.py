"""Cryptographic helpers: app secret, encryption at rest, tokens, password hashing."""

from __future__ import annotations

import base64
import hashlib
import hmac
import os
import secrets
from functools import lru_cache

from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerificationError
from cryptography.fernet import Fernet, InvalidToken
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

from . import config

BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"

# Fixed PACK value returned by NTAG21x on successful PWD_AUTH.
NFC_PACK = bytes([0x49, 0x56])  # "IV"

_hasher = PasswordHasher()


def ensure_secret() -> bytes:
    """Create /data/secret.key on first start and return its 32 raw bytes."""
    path = config.secret_path()
    if not path.exists():
        path.parent.mkdir(parents=True, exist_ok=True)
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(fd, "w") as f:
            f.write(secrets.token_hex(32))
    app_secret.cache_clear()
    return app_secret()


@lru_cache(maxsize=1)
def app_secret() -> bytes:
    return bytes.fromhex(config.secret_path().read_text().strip())


def _derive(purpose: bytes, length: int = 32) -> bytes:
    return HKDF(algorithm=hashes.SHA256(), length=length, salt=None, info=purpose).derive(app_secret())


def _fernet() -> Fernet:
    return Fernet(base64.urlsafe_b64encode(_derive(b"inventa-settings-encryption")))


def encrypt(plain: str) -> str:
    return _fernet().encrypt(plain.encode()).decode()


def decrypt(token: str) -> str | None:
    try:
        return _fernet().decrypt(token.encode()).decode()
    except InvalidToken:
        return None


def base62_token(bits: int = 128) -> str:
    """Random base62 token with at least `bits` of entropy."""
    n = secrets.randbits(bits)
    length = -(-bits * 1000 // 5954)  # ceil(bits / log2(62))
    out = []
    for _ in range(length):
        n, r = divmod(n, 62)
        out.append(BASE62[r])
    return "".join(reversed(out))


def is_base62(value: str) -> bool:
    return bool(value) and all(c in BASE62 for c in value)


def hash_token(token: str) -> str:
    """Tokens are stored as SHA-256; they carry enough entropy that no KDF is needed."""
    return hashlib.sha256(token.encode()).hexdigest()


def hash_password(password: str) -> str:
    return _hasher.hash(password)


def verify_password(password_hash: str, password: str) -> bool:
    try:
        return _hasher.verify(password_hash, password)
    except (VerificationError, InvalidHashError):
        return False


def nfc_password() -> bytes:
    """NTAG21x PWD (4 bytes), one for the whole server. Derived from the app
    secret, so it never changes and the app can keep it for offline writes."""
    return _derive(b"inventa-nfc-password", 4)


def legacy_nfc_password(tag_token: str) -> bytes:
    """Per-tag PWD used before the server-wide one: first 4 bytes of
    HMAC-SHA256(app secret, tag_token). Still needed to open tags written back then."""
    return hmac.new(app_secret(), tag_token.encode(), hashlib.sha256).digest()[:4]


def mask_secret(value: str | None) -> str | None:
    if not value:
        return None
    prefix = "sk-or-" if value.startswith("sk-or-") else value[:3]
    return f"{prefix}…{value[-4:]}"
