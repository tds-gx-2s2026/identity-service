-- #133: estado "En revision", que social-service pone al acumular denuncias de
-- cinco cuentas distintas. Bloquea el login y el refresh igual que SUSPENDED.
ALTER TABLE users DROP CONSTRAINT ck_users_status;
ALTER TABLE users
    ADD CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'UNDER_REVIEW', 'DELETED'));
