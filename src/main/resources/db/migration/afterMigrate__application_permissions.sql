-- Converge también cuando no hay versiones pendientes. Solo modifica el rol de la app.
DO $$
DECLARE
    app_role TEXT := '${application_role}';
BEGIN
    IF app_role = current_user THEN
        RAISE EXCEPTION 'El rol de aplicación debe ser distinto del migrador (%)', current_user;
    END IF;
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = app_role) THEN
        RAISE EXCEPTION 'El rol de aplicación % no existe. Debe crearlo el administrador con preparar-bases.sql (RDS) o scripts/postgres/init-roles.sql (local/CI).', app_role;
    END IF;

    EXECUTE format('REVOKE ALL PRIVILEGES ON DATABASE %I FROM %I', current_database(), app_role);
    EXECUTE format('GRANT CONNECT ON DATABASE %I TO %I', current_database(), app_role);
    EXECUTE format('REVOKE ALL PRIVILEGES ON SCHEMA public FROM %I', app_role);
    EXECUTE format('GRANT USAGE ON SCHEMA public TO %I', app_role);

    EXECUTE format('REVOKE ALL PRIVILEGES ON ALL TABLES IN SCHEMA public FROM %I', app_role);
    EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO %I', app_role);
    EXECUTE format('REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public FROM %I', app_role);
    EXECUTE format('GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO %I', app_role);

    -- Los tests de upgrade también arrancan con un target anterior a V13.
    IF to_regclass('public.admin_audit_logs') IS NOT NULL THEN
        EXECUTE format('REVOKE ALL PRIVILEGES ON TABLE public.admin_audit_logs FROM %I', app_role);
        EXECUTE format('GRANT SELECT, INSERT ON TABLE public.admin_audit_logs TO %I', app_role);
    END IF;
    EXECUTE format('REVOKE ALL PRIVILEGES ON TABLE public.flyway_schema_history FROM %I', app_role);
    EXECUTE format('GRANT SELECT ON TABLE public.flyway_schema_history TO %I', app_role);
END;
$$;
