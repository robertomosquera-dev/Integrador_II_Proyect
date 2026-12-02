"""Agregar relaciones de permisos con usuarios y administradores."""

from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql


revision = "a3640701cf4d"
down_revision = "8c3e92a7d411"
branch_labels = None
depends_on = None


permission_target = postgresql.ENUM(
    "ADMIN",
    "USER",
    name="permission_target",
    create_type=False,
)


def upgrade() -> None:
    # Primero creamos el tipo enum en PostgreSQL.
    permission_target.create(
        op.get_bind(),
        checkfirst=True,
    )

    # Después podemos utilizarlo en la columna.
    op.add_column(
        "permissions",
        sa.Column(
            "target",
            permission_target,
            nullable=False,
        ),
    )

    op.create_table(
        "admin_permissions",
        sa.Column(
            "admin_id",
            sa.Uuid(),
            nullable=False,
        ),
        sa.Column(
            "permission_id",
            sa.Uuid(),
            nullable=False,
        ),
        sa.ForeignKeyConstraint(
            ["admin_id"],
            ["admins.id"],
        ),
        sa.ForeignKeyConstraint(
            ["permission_id"],
            ["permissions.id"],
        ),
        sa.PrimaryKeyConstraint(
            "admin_id",
            "permission_id",
        ),
    )

    op.create_table(
        "user_permissions",
        sa.Column(
            "user_id",
            sa.Uuid(),
            nullable=False,
        ),
        sa.Column(
            "permission_id",
            sa.Uuid(),
            nullable=False,
        ),
        sa.ForeignKeyConstraint(
            ["user_id"],
            ["users.id"],
        ),
        sa.ForeignKeyConstraint(
            ["permission_id"],
            ["permissions.id"],
        ),
        sa.PrimaryKeyConstraint(
            "user_id",
            "permission_id",
        ),
    )


def downgrade() -> None:
    op.drop_table("user_permissions")
    op.drop_table("admin_permissions")
    op.drop_column("permissions", "target")

    permission_target.drop(
        op.get_bind(),
        checkfirst=True,
    )