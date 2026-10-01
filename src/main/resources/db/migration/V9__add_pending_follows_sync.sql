-- Marca de aceptación pendiente de follows en social-service tras pasar la cuenta a pública.
-- No NULL = Social todavía no confirmó con 2xx; el barrido de reconciliación la reintenta.
-- Sin backfill: la versión anterior (#42) no llegó a un ambiente desplegado (spec 217, §3.3).
ALTER TABLE users ADD COLUMN pending_follows_sync_requested_at TIMESTAMP WITH TIME ZONE;

-- Índice parcial para el barrido (mismo estilo que idx_users_deletion_reconcile en V7).
CREATE INDEX idx_users_pending_follows_sync
    ON users (id)
    WHERE pending_follows_sync_requested_at IS NOT NULL;
