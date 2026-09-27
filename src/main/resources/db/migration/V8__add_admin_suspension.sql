-- #162: bloqueo administrativo. Guarda la ultima suspension (motivo
-- obligatorio, quien y cuando): se conserva al reactivar y la reemplaza la
-- siguiente. El historial completo queda para los audit logs (#55).
-- TEXT porque el motivo se guarda escapado como el resto del texto libre y el
-- escape puede superar el tope de 500 caracteres que valida la API.
-- suspended_by sin FK: las cuentas se borran con soft-delete y es un puntero de auditoria.
ALTER TABLE users ADD COLUMN suspension_reason TEXT;
ALTER TABLE users ADD COLUMN suspended_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE users ADD COLUMN suspended_by UUID;
