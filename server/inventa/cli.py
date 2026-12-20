"""Admin commands, run inside the container: `inventa <command>` (or `python -m inventa`).

    inventa link-oidc <username> <sub> [--create] [--display-name NAME] [--issuer URL]
    inventa unlink-oidc <username> [--issuer URL]
    inventa list-oidc

The issuer defaults to OIDC_ISSUER from the environment, the same value the
server uses, so a link made here matches the next login.
"""

from __future__ import annotations

import argparse
import os
import sys

from sqlalchemy import select


def _open_db():
    from . import config, events, migrate  # noqa: F401 - events assigns sync sequence numbers
    from .db import WriteSession, init_engine

    if not config.db_path().exists():
        sys.exit(f"Keine Datenbank unter {config.db_path()} (INVENTA_DATA_DIR prüfen).")
    init_engine()
    migrate.upgrade()
    return WriteSession()


def _issuer(args) -> str:
    issuer = (args.issuer or os.environ.get("OIDC_ISSUER", "")).strip()
    if not issuer:
        sys.exit("Kein Issuer: OIDC_ISSUER setzen oder --issuer angeben.")
    return issuer


def _user(db, username: str):
    from .models import User

    return db.scalar(select(User).where(User.username == username.strip().lower(), User.deleted_at.is_(None)))


def cmd_link(args) -> None:
    from .models import User
    from .routers.auth_routes import USERNAME_RE
    from .routers.oidc_routes import link_identity

    issuer = _issuer(args)
    subject = args.sub.strip()
    if not subject or len(subject) > 255:
        sys.exit("Ungültiger sub.")
    with _open_db() as db:
        user = _user(db, args.username)
        if user is None:
            if not args.create:
                sys.exit(f"Benutzer {args.username!r} gibt es nicht (zum Anlegen ohne Passwort: --create).")
            username = args.username.strip().lower()
            if not USERNAME_RE.match(username):
                sys.exit("Benutzername: 2–64 Zeichen, nur a–z, 0–9, Punkt, Minus, Unterstrich.")
            if db.scalar(select(User).where(User.username == username)):
                sys.exit(f"Der Benutzername {username!r} gehört zu einem gelöschten Konto.")
            # Member without password: signs in via Authentik only.
            user = User(username=username, display_name=(args.display_name or "").strip() or username,
                        password_hash="", role="member")
            db.add(user)
            db.flush()
            print(f"Benutzer {username} angelegt (Mitglied, ohne Passwort).")
        try:
            link_identity(db, user.id, issuer, subject)
        except ValueError:
            sys.exit("Dieser sub ist schon mit einem anderen Benutzer verknüpft (erst dort unlink-oidc).")
        db.commit()
        print(f"{user.username} ist mit {subject} verknüpft ({issuer}).")


def cmd_unlink(args) -> None:
    from .routers.oidc_routes import unlink_identity

    with _open_db() as db:
        user = _user(db, args.username)
        if user is None:
            sys.exit(f"Benutzer {args.username!r} gibt es nicht.")
        n = unlink_identity(db, user.id, args.issuer.strip() if args.issuer else None)
        db.commit()
        print(f"{n} Verknüpfung(en) von {user.username} gelöst." if n else f"{user.username} war nicht verknüpft.")


def cmd_list(_args) -> None:
    from .models import OidcIdentity, User

    with _open_db() as db:
        rows = db.execute(select(User.username, OidcIdentity.subject, OidcIdentity.issuer)
                          .join(OidcIdentity, OidcIdentity.user_id == User.id).order_by(User.username)).all()
    if not rows:
        print("Keine Verknüpfungen.")
    for username, subject, issuer in rows:
        print(f"{username}\t{subject}\t{issuer}")


def main(argv: list[str] | None = None) -> None:
    parser = argparse.ArgumentParser(prog="inventa", description="Inventa-Verwaltung")
    sub = parser.add_subparsers(dest="command", required=True)

    p = sub.add_parser("link-oidc", help="Benutzer mit einem Authentik-Konto (sub) verknüpfen")
    p.add_argument("username")
    p.add_argument("sub", help="sub-Claim aus Authentik")
    p.add_argument("--create", action="store_true", help="fehlenden Benutzer als Mitglied ohne Passwort anlegen")
    p.add_argument("--display-name", help="Anzeigename beim Anlegen")
    p.add_argument("--issuer", help="Standard: OIDC_ISSUER")
    p.set_defaults(func=cmd_link)

    p = sub.add_parser("unlink-oidc", help="Authentik-Verknüpfung eines Benutzers lösen")
    p.add_argument("username")
    p.add_argument("--issuer", help="nur diesen Issuer (Standard: alle)")
    p.set_defaults(func=cmd_unlink)

    p = sub.add_parser("list-oidc", help="alle Verknüpfungen zeigen")
    p.set_defaults(func=cmd_list)

    args = parser.parse_args(argv)
    args.func(args)


if __name__ == "__main__":
    main()
