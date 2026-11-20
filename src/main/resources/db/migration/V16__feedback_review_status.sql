-- #61: bandeja del backoffice. Un reporte nace NEW; un administrador lo marca
-- READ (sigue en la bandeja) o RESOLVED (sale de la bandeja principal). Nunca se
-- borra: user_id no tiene foreign key y la baja de cuenta es logica (CA.3).
ALTER TABLE feedback_reports
    ADD COLUMN status VARCHAR(8) NOT NULL DEFAULT 'NEW' CHECK (status IN ('NEW', 'READ', 'RESOLVED')),
    ADD COLUMN read_at TIMESTAMPTZ,
    ADD COLUMN read_by UUID,
    ADD COLUMN resolved_at TIMESTAMPTZ,
    ADD COLUMN resolved_by UUID;

ALTER TABLE feedback_reports
    ADD CONSTRAINT ck_feedback_status_read CHECK ((status = 'NEW') = (read_at IS NULL)),
    ADD CONSTRAINT ck_feedback_status_resolved CHECK ((status = 'RESOLVED') = (resolved_at IS NOT NULL));

CREATE INDEX ix_feedback_status_created ON feedback_reports (status, created_at DESC, id DESC);
