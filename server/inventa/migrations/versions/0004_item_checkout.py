"""item checkout (Entnahme)

Revision ID: 0004
Revises: 0003
Create Date: 2026-12-12 17:30:00.000000
"""

from alembic import op
import sqlalchemy as sa

import inventa.models


revision = '0004'
down_revision = '0003'
branch_labels = None
depends_on = None


def upgrade() -> None:
    with op.batch_alter_table('items', schema=None) as batch_op:
        batch_op.add_column(sa.Column('checked_out_at', inventa.models.UTCDateTime(), nullable=True))
        batch_op.add_column(sa.Column('checked_out_by', sa.String(length=36), nullable=True))
        batch_op.add_column(sa.Column('checkout_reason', sa.Text(), nullable=False, server_default=''))
        batch_op.create_index('ix_items_checked_out_at', ['checked_out_at'], unique=False)


def downgrade() -> None:
    with op.batch_alter_table('items', schema=None) as batch_op:
        batch_op.drop_index('ix_items_checked_out_at')
        batch_op.drop_column('checkout_reason')
        batch_op.drop_column('checked_out_by')
        batch_op.drop_column('checked_out_at')
