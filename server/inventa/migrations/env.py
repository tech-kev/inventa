from alembic import context

from inventa.db import engine
from inventa.models import Base

target_metadata = Base.metadata


def run_migrations_online() -> None:
    connectable = context.config.attributes.get("connection")
    if connectable is None:
        with engine().connect() as connection:
            _run(connection)
    else:
        _run(connectable)


def _include_object(obj, name, type_, reflected, compare_to) -> bool:
    # The FTS5 virtual table and its shadow tables are managed by hand.
    return not (type_ == "table" and name and name.startswith("items_fts"))


def _run(connection) -> None:
    context.configure(
        connection=connection,
        target_metadata=target_metadata,
        render_as_batch=True,
        include_object=_include_object,
    )
    with context.begin_transaction():
        context.run_migrations()


run_migrations_online()
