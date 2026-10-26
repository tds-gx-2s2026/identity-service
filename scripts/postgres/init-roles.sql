-- Solo desarrollo/CI. Ejecutar como el administrador de PostgreSQL.
-- Las contraseñas llegan del entorno del contenedor, nunca por argumentos.
\set ON_ERROR_STOP on
\getenv db_name POSTGRES_DB
\getenv owner_password SPRING_FLYWAY_PASSWORD
\getenv app_password DB_PASSWORD

SELECT 'CREATE ROLE identity_owner' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'identity_owner') \gexec
SELECT 'CREATE ROLE identity_app' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'identity_app') \gexec
ALTER ROLE identity_owner WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION
    CONNECTION LIMIT 30 PASSWORD :'owner_password';
ALTER ROLE identity_app WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION
    CONNECTION LIMIT 30 PASSWORD :'app_password';
ALTER DATABASE :"db_name" OWNER TO identity_owner;
REVOKE ALL ON DATABASE :"db_name" FROM PUBLIC, identity_app;
GRANT CONNECT ON DATABASE :"db_name" TO identity_app;
ALTER SCHEMA public OWNER TO identity_owner;
REVOKE ALL ON SCHEMA public FROM PUBLIC, identity_app;
-- Volúmenes previos: el anterior usuario de Compose puede haber creado objetos.
SELECT format('ALTER TABLE public.%I OWNER TO identity_owner', tablename)
FROM pg_tables WHERE schemaname = 'public' \gexec
SELECT format('ALTER SEQUENCE public.%I OWNER TO identity_owner', sequencename)
FROM pg_sequences WHERE schemaname = 'public' \gexec
SELECT format('ALTER FUNCTION %s OWNER TO identity_owner', oid::regprocedure)
FROM pg_proc WHERE pronamespace = 'public'::regnamespace \gexec
