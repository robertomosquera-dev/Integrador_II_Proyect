"""Add active/inactive status to admins.

Revision ID: 8c3e92a7d411
Revises: 94b20242a95c
"""

from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql


revision = "8c3e92a7d411"
down_revision = "94b20242a95c"
branch_labels = None
depends_on = None


admin_status = postgresql.ENUM("ACTIVE", "INACTIVE", name="admin_status")


def upgrade() -> None:
    admin_status.create(op.get_bind(), checkfirst=True)
    op.add_column(
        "admins",
        sa.Column(
            "status",
            admin_status,
            nullable=False,
            server_default="ACTIVE",
        ),
    )


def downgrade() -> None:
    op.drop_column("admins", "status")
    admin_status.drop(op.get_bind(), checkfirst=True)
