"""Durable notification intentions and device generation identity."""
from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects.postgresql import JSONB
revision = 'f124ab809e31'
down_revision = '1060f6ca3061'
branch_labels = None
depends_on = None


def upgrade():
    op.create_table('user_notification_outbox',
        sa.Column('id', sa.Uuid(), primary_key=True),
        sa.Column('user_id', sa.Uuid(), nullable=False),
        sa.Column('event_type', sa.String(60), nullable=False),
        sa.Column('correlation_id', sa.Uuid(), nullable=False),
        sa.Column('topic', sa.String(80), nullable=False),
        sa.Column('payload', JSONB(), nullable=True),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.Column('published_at', sa.DateTime(timezone=True)),
        sa.Column('cancelled_at', sa.DateTime(timezone=True)),
        sa.Column('attempts', sa.Integer(), server_default='0', nullable=False),
        sa.Column('next_attempt_at', sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.Column('lease_until', sa.DateTime(timezone=True)),
        sa.Column('lease_id', sa.Uuid()),
        sa.Column('last_error', sa.String(80)))
    op.create_index('ix_user_notification_outbox_next_attempt_at', 'user_notification_outbox', ['next_attempt_at'])
    op.create_index('ix_user_notification_outbox_user_id', 'user_notification_outbox', ['user_id'])
    # Older device-change installations created this existing domain table outside Alembic.
    if not sa.inspect(op.get_bind()).has_table('device_change_requests'):
        op.create_table('device_change_requests',
            sa.Column('id', sa.Uuid(), primary_key=True),
            sa.Column('user_id', sa.Uuid(), sa.ForeignKey('users.id', ondelete='CASCADE'), nullable=False),
            sa.Column('old_device', sa.String(50), nullable=False),
            sa.Column('new_device', sa.String(50), nullable=False),
            sa.Column('status', sa.String(25), nullable=False),
            sa.Column('expires_at', sa.DateTime(timezone=True), nullable=False),
            sa.Column('code_expires_at', sa.DateTime(timezone=True)),
            sa.Column('credential_hash', sa.String(64), unique=True),
            sa.Column('code_hash', sa.String(255)),
            sa.Column('attempts', sa.Integer(), server_default='0', nullable=False),
            sa.CheckConstraint("status IN ('pending','awaiting_verification','completed','expired','locked','cancelled')"),
            sa.CheckConstraint('attempts BETWEEN 0 AND 5'))
        op.create_index('ix_device_change_requests_user_id', 'device_change_requests', ['user_id'])
    op.add_column('device_change_requests', sa.Column('notification_generation', sa.Uuid(), nullable=True))
    op.create_index('ix_device_change_requests_notification_generation', 'device_change_requests', ['notification_generation'], unique=True)


def downgrade():
    op.drop_index('ix_device_change_requests_notification_generation', table_name='device_change_requests')
    op.drop_column('device_change_requests', 'notification_generation')
    op.drop_table('user_notification_outbox')
