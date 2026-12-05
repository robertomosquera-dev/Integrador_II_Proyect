"""One-time context for automatic session after email activation."""

from alembic import op
import sqlalchemy as sa

revision = "b3c4d2e850a1"
down_revision = "f124ab809e31"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("users", sa.Column("registration_context_hash", sa.String(64), nullable=True))
    op.add_column("users", sa.Column("registration_context_expires_at", sa.DateTime(timezone=True), nullable=True))


def downgrade() -> None:
    op.drop_column("users", "registration_context_expires_at")
    op.drop_column("users", "registration_context_hash")
