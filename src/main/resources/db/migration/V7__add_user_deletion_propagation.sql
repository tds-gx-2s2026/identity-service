-- Add deletion propagation tracking columns to users table
-- This enables identity-service to track and reconcile user deletion propagation to social and post services.

ALTER TABLE users ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE users ADD COLUMN social_propagated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE users ADD COLUMN post_propagated_at TIMESTAMP WITH TIME ZONE;

-- Backfill deleted_at for existing DELETED users.
-- This value is a baseline for reconciliation, not a historically accurate deletion timestamp.
-- Users marked DELETED before this migration will use the current timestamp as the starting point
-- for reconciliation attempts.
UPDATE users SET deleted_at = CURRENT_TIMESTAMP
WHERE status = 'DELETED' AND deleted_at IS NULL;

-- Index for the reconciliation sweep:
-- Selects users with status = 'DELETED' and at least one destination not yet propagated.
-- Partial index matches V1's existing patterns (e.g., idx_email_verification_tokens_user_unused).
CREATE INDEX idx_users_deletion_reconcile
    ON users (status, id)
    WHERE status = 'DELETED' AND (social_propagated_at IS NULL OR post_propagated_at IS NULL);
