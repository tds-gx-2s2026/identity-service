-- udesa-x#135: identity también avisa a messaging-service cuando se elimina una cuenta,
-- con el mismo seguimiento y barrido de reconciliación que social y post (ADR 0005).

ALTER TABLE users ADD COLUMN messaging_propagated_at TIMESTAMP WITH TIME ZONE;

-- Las cuentas eliminadas antes de esta migración no tienen mensajes: messaging-service
-- no existía cuando se dieron de baja. Se marcan como propagadas para que el barrido
-- no le mande un aviso por cada baja histórica.
UPDATE users SET messaging_propagated_at = CURRENT_TIMESTAMP
WHERE status = 'DELETED';

DROP INDEX idx_users_deletion_reconcile;

CREATE INDEX idx_users_deletion_reconcile
    ON users (status, id)
    WHERE status = 'DELETED'
      AND (social_propagated_at IS NULL OR post_propagated_at IS NULL OR messaging_propagated_at IS NULL);
