-- #50: alta de administradores con contraseña temporal (spec docs/specs/50-creacion-de-administradores.md).
-- must_change_password: el próximo ingreso exige cambiarla y no emite tokens hasta hacerlo.
-- temporary_password_expires_at: vencimiento de la temporal (24 h); null si no hay una vigente.
ALTER TABLE users ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users ADD COLUMN temporary_password_expires_at TIMESTAMP WITH TIME ZONE;
