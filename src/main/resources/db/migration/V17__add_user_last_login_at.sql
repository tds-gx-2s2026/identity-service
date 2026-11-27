-- #172 (#58 E.5 H9): ultima conexion de la cuenta para el Backoffice. La escribe
-- Identity en cada inicio de sesion exitoso (app, Backoffice y cambio de la
-- contrasena temporal); no la tocan los intentos fallidos ni el refresh. Sin
-- backfill: las cuentas que no volvieron a entrar desde este cambio quedan en NULL.
ALTER TABLE users ADD COLUMN last_login_at TIMESTAMPTZ;
