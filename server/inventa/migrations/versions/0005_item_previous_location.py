"""taken-out items leave their location; remember where they were

Revision ID: 0005
Revises: 0004
Create Date: 2026-12-13 16:30:00.000000
"""

from alembic import op
import sqlalchemy as sa


revision = '0005'
down_revision = '0004'
branch_labels = None
depends_on = None


def upgrade() -> None:
    with op.batch_alter_table('items', schema=None) as batch_op:
        batch_op.add_column(sa.Column('previous_location_id', sa.String(length=36), nullable=True))
    # Items already taken out move out of their location. A fresh seq each, so devices pull the change.
    conn = op.get_bind()
    ids = conn.execute(sa.text(
        "SELECT id FROM items WHERE checked_out_at IS NOT NULL AND location_id IS NOT NULL ORDER BY seq")).scalars().all()
    for item_id in ids:
        seq = conn.execute(sa.text("UPDATE sync_state SET last_seq = last_seq + 1 WHERE id = 1 RETURNING last_seq")).scalar_one()
        conn.execute(sa.text("UPDATE items SET previous_location_id = location_id, location_id = NULL, seq = :seq WHERE id = :id"),
                     {"seq": seq, "id": item_id})


def downgrade() -> None:
    op.execute("UPDATE items SET location_id = previous_location_id WHERE checked_out_at IS NOT NULL AND location_id IS NULL")
    with op.batch_alter_table('items', schema=None) as batch_op:
        batch_op.drop_column('previous_location_id')
