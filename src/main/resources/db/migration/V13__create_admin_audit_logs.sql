CREATE TABLE admin_audit_logs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    actor_id UUID NOT NULL,
    actor_email VARCHAR(320) NOT NULL,
    action VARCHAR(64) NOT NULL,
    target_user_id UUID,
    detail TEXT
);

CREATE INDEX idx_admin_audit_logs_created_at_id ON admin_audit_logs (created_at DESC, id DESC);

CREATE FUNCTION reject_admin_audit_log_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Los logs de auditoría son inmutables';
END;
$$;

CREATE TRIGGER admin_audit_logs_reject_update_delete
    BEFORE UPDATE OR DELETE ON admin_audit_logs
    FOR EACH ROW EXECUTE FUNCTION reject_admin_audit_log_mutation();

CREATE TRIGGER admin_audit_logs_reject_truncate
    BEFORE TRUNCATE ON admin_audit_logs
    FOR EACH STATEMENT EXECUTE FUNCTION reject_admin_audit_log_mutation();
