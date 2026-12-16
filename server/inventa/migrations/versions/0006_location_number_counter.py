"""location numbers count up monotonically, purged numbers are not reused

Revision ID: 0006
Revises: 0005
Create Date: 2026-12-16 12:00:00.000000
"""

from alembic import op
import sqlalchemy as sa


revision = '0006'
down_revision = '0005'
branch_labels = None
depends_on = None


def upgrade() -> None:
    with op.batch_alter_table('sync_state', schema=None) as batch_op:
        batch_op.add_column(sa.Column('last_location_number', sa.Integer(), nullable=False, server_default='0'))
    # Start at the highest number in use. Numbers of locations purged before this migration are unknown.
    op.execute("UPDATE sync_state SET last_location_number = (SELECT COALESCE(MAX(number), 0) FROM locations) WHERE id = 1")


def downgrade() -> None:
    with op.batch_alter_table('sync_state', schema=None) as batch_op:
        batch_op.drop_column('last_location_number')
