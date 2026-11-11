# Spec #253 — Credenciales separadas para Flyway y la aplicación

- Issue: `tds-gx-2s2026/udesa-x#253` ([TECH][DB][Identity]).
- Repos afectados: `identity-service` (configuración, permisos, despliegue y pruebas) y `udesa-x`
  (`scripts/migracion-rds/`, que crea el rol nuevo con el administrador de RDS, y el spec #254).
- Relacionado: `udesa-x#254` (migración a RDS; su spec `udesa-x/docs/specs/254-migracion-rds.md`
  depende de esta issue) y el spec de despliegue continuo `udesa-x/docs/specs/68-continuous-deployment.md`.

## 1. Problema y resultado esperado

Hoy Identity usa un solo usuario de PostgreSQL para todo. En producción (RDS, desde el 26/10) es
`identity_owner`: dueño de `identity_db` y de todas las tablas, porque Flyway las creó con él. La
aplicación puede crear, alterar y borrar tablas, y también desactivar los triggers que protegen
`admin_audit_logs` (`ALTER TABLE ... DISABLE TRIGGER`), porque es dueña de la tabla. Por eso el spec
#55 descartó un `REVOKE` como protección.

Resultado: Flyway migra con `identity_owner` y la aplicación trabaja con `identity_app`, un rol que
solo lee y escribe datos. En Kubernetes la credencial de migraciones no llega al contenedor de la
aplicación: Flyway corre en un initContainer.

## 2. Criterios de aceptación (de #253)

- CA.1: los usuarios de Flyway y de la aplicación son distintos y sus permisos están documentados.
- CA.2: Flyway ejecuta las migraciones con su usuario propio, incluyendo la creación del esquema y
  la actualización de una base existente.
- CA.3: las conexiones normales de Identity usan el usuario restringido y los flujos del servicio
  siguen funcionando.
- CA.4: las pruebas sobre PostgreSQL real verifican las operaciones de datos necesarias y el rechazo
  de DDL y de administración de roles desde el usuario de aplicación.
- CA.5: los permisos contemplan tablas, secuencias y los objetos creados por nuevas migraciones; la
  separación no depende de dar permisos de propietario a la aplicación.
- CA.6: se conservan la inserción y la consulta necesarias de `admin_audit_logs` y sus protecciones
  frente a modificación, borrado y `TRUNCATE`.
- CA.7: las credenciales están separadas en configuración y secretos, sin versionarlas ni exponerlas
  en logs. Se documenta cómo configurarlas en el entorno desplegado y se verifica el arranque y el
  funcionamiento de Identity allí.

La verificación en el entorno desplegado (última parte de CA.7) se hace después del merge, con el
procedimiento de §7. Hasta entonces esa casilla queda abierta.

## 3. Decisiones

| # | Decisión | Descartado |
|---|---|---|
| D1 | El migrador es `identity_owner`, el rol que ya creó `preparar-bases.sql` y que es dueño de todo en RDS. La aplicación usa un rol nuevo, `identity_app`. | Renombrar `identity_owner` a `identity_migrator` (cambia secretos y el script de RDS sin ganar nada); crear un migrador nuevo y pasarle la propiedad de los objetos |
| D2 | En Kubernetes, Flyway corre en un initContainer `migrate` con la misma imagen y solo las credenciales del migrador. El contenedor de la aplicación recibe solo las de `identity_app` y arranca con Flyway desactivado. Cumple D5 y §4 del spec #254, sigue el patrón de social (initContainer `migrate`) y el pipeline ya cambia la imagen de los initContainers y los quita en un rollback (spec #68). | Flyway en el proceso de la aplicación con dos conexiones: la credencial del migrador quedaría en el pod de la app. Un Job aparte por despliegue: más piezas para lo mismo |
| D3 | Fuera de Kubernetes (local y CI), Flyway sigue corriendo al arrancar la aplicación, pero con su propio usuario: Spring Boot arma la conexión de Flyway con `SPRING_FLYWAY_USER` y `SPRING_FLYWAY_PASSWORD` sobre la URL de la aplicación. | Exigir el initContainer también en local |
| D4 | Los permisos de `identity_app` los aplica un callback SQL `afterMigrate` de Flyway que corre con el migrador después de cada migración, aunque no haya ninguna pendiente. Es idempotente y converge: cubre la base de RDS que ya existe, las tablas de migraciones futuras y cualquier permiso cambiado a mano. | `ALTER DEFAULT PRIVILEGES` solo (no arregla la base existente ni un rol creado después); un script manual aparte (se desincroniza del esquema) |
| D5 | El rol `identity_app` lo crea el administrador de RDS en `udesa-x/scripts/migracion-rds/preparar-bases.sql`. `identity_owner` no tiene `CREATEROLE` y no puede crearlo. | Crear el rol desde una migración |
| D6 | El workflow de deploy falla antes de aplicar manifiestos si faltan los secretos del migrador o si el usuario del migrador es el mismo que el de la aplicación. Con la estrategia `Recreate`, aplicar un Deployment roto bajaría el pod que funciona. | Confiar en que el initContainer falle (para entonces el pod anterior ya está abajo) |

## 4. Roles y permisos

| Rol | Lo crea | Para qué | Permisos |
|---|---|---|---|
| administrador de RDS | `create-db-instance` | Solo `preparar-bases.sql` | Nunca llega a un pod de Identity |
| `identity_owner` | `preparar-bases.sql` | Flyway | Dueño de `identity_db`, del esquema `public` y de todos los objetos. Sin `CREATEDB` ni `CREATEROLE` |
| `identity_app` | `preparar-bases.sql` (nuevo) | Conexiones de la aplicación | `CONNECT` a `identity_db`; lo que da el callback (abajo). Sin `CREATEDB`, `CREATEROLE` ni `TEMP` |

El callback `afterMigrate` deja a `identity_app` exactamente con:

- `USAGE` en el esquema `public` (sin `CREATE`);
- `SELECT`, `INSERT`, `UPDATE` y `DELETE` en todas las tablas del esquema, salvo las dos de abajo;
- `USAGE` y `SELECT` en todas las secuencias;
- `admin_audit_logs`: solo `SELECT` e `INSERT`;
- `flyway_schema_history`: solo `SELECT` (lo necesita un rollback a una versión anterior a #253, que
  todavía corre Flyway en el proceso de la aplicación; ver §7);
- ninguna tabla con `TRUNCATE`, `REFERENCES` ni `TRIGGER`.

Invariantes del callback:

- Revoca los privilegios de `identity_app` que no estén en la lista, así converge aunque alguien los
  haya dado a mano.
- Si el rol de la aplicación no existe, falla con un mensaje que explica cómo crearlo. Si coincide con
  el usuario que corre Flyway, también falla: nunca le revoca nada al migrador.
- No toca otros roles.
- El nombre del rol llega por un placeholder de Flyway con default `identity_app`.

`admin_audit_logs` queda protegida en dos capas: `identity_app` no tiene `UPDATE`, `DELETE` ni
`TRUNCATE`, y no puede desactivar los triggers de V13 porque no es dueña de la tabla. Los triggers
siguen rechazando esas operaciones también para el dueño.

## 5. Configuración

| Variable | Local y CI | initContainer `migrate` | Contenedor de la app |
|---|---|---|---|
| `DATABASE_URL` o `DB_HOST`/`DB_PORT`/`DB_NAME` | sí | como `SPRING_FLYWAY_URL` | sí |
| `DB_USERNAME` / `DB_PASSWORD` | `identity_app` | no | `identity_app` |
| `SPRING_FLYWAY_USER` / `SPRING_FLYWAY_PASSWORD` | `identity_owner` | `identity_owner` | no |
| `SPRING_FLYWAY_ENABLED` | (default `true`) | — | `false` |

Requisitos:

- `application.properties` no define `spring.flyway.user` ni `spring.flyway.password` con un default
  vacío. En Spring Boot 4.1, un usuario vacío no cae en la conexión de la aplicación: arma una
  conexión de Flyway con usuario `""`.
- Secretos de GitHub de identity-service: `DB_USERNAME` y `DB_PASSWORD` pasan a ser los de
  `identity_app`; se agregan `DB_MIGRATION_USERNAME` y `DB_MIGRATION_PASSWORD`. El Secret de
  Kubernetes suma `db-migration-username` y `db-migration-password`, que solo referencia el
  initContainer.
- Nunca se imprime una credencial en los logs del pipeline, del initContainer ni de la aplicación.
- `docker-compose.yml`: Postgres con un superusuario administrador aparte y un script de init
  idempotente que crea `identity_owner` (dueño de `identity_db`, sin superusuario) e `identity_app`,
  como en RDS. El mismo script se puede correr a mano sobre un volumen existente. Los runners de
  tests (`tests`, `integration-tests`) y el servicio `identity-service` usan `identity_app` para la
  aplicación e `identity_owner` para Flyway.

## 6. Modo solo-migración (initContainer)

Requisitos:

- Usa la misma imagen y el mismo jar que la aplicación. V11 es una migración Java que usa
  `HtmlUtils` de Spring, así que la imagen oficial de Flyway no sirve.
- Aplica las migraciones con la misma configuración de Flyway que la aplicación: propiedades
  `spring.flyway.*`, ubicaciones, placeholders y callbacks. Una prueba lo demuestra (§8, P1).
- No levanta servidor web, JPA, schedulers, reconciliadores, el bootstrap del primer SUPERADMIN, mail
  ni S3.
- Termina con código 0 si migró y con un código distinto de 0 si falló. El log saneado conserva
  `logger`, `error_type` y `error_code` (SQLState), sin mensaje ni stack de la excepción, con los
  mismos registros en stdout y OTLP según el [spec #288](288-logs-saneados.md).

Sugerencia de implementación: una clase con `main` que arme un contexto de Spring Boot con solo la
autoconfiguración de Flyway y, si hace falta, la de DataSource, lanzada con
`java -Dloader.main=<clase> -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher`.

## 7. Despliegue, orden de rollout y rollback

Cambios en identity-service:

- `k8s/deployment.yaml`:
  - initContainer `migrate` con la imagen del servicio, el comando del modo solo-migración, la URL
    de la base y las credenciales del migrador;
  - el contenedor principal conserva sus variables (con `DB_USERNAME`/`DB_PASSWORD` de
    `identity_app`) y suma `SPRING_FLYWAY_ENABLED=false`.
- `k8s/secret.template.yaml` y `deploy.yml`:
  - claves y variables nuevas del migrador;
  - un paso que valida los secretos antes de completar el Secret (D6);
  - "Logs si falló" muestra también los logs del initContainer `migrate`.

Orden seguro en producción. Cada paso es un cambio en producción y se hace con autorización explícita:

1. Crear `identity_app` en RDS: mergear el PR de `udesa-x` (rol `identity_app` en `preparar-bases.sql`),
   cargar el secreto `IDENTITY_APP_DB_PASSWORD` en `udesa-x` y correr el workflow `RDS - preparar bases`.
2. En identity-service, cargar únicamente `DB_MIGRATION_USERNAME=identity_owner` y `DB_MIGRATION_PASSWORD`
   con el valor de `IDENTITY_DB_PASSWORD`; el código viejo en ejecución los ignora y sigue usando
   `DB_USERNAME`/`DB_PASSWORD` (`identity_owner`).
3. Mergear el PR de identity-service. El deploy automático frena en el paso "Validar credenciales de base"
   porque `DB_USERNAME` todavía es igual a `DB_MIGRATION_USERNAME`, por lo que no aplica manifiestos y el
   pod viejo sigue arriba y saludable.
4. Cambiar en identity-service los secretos `DB_USERNAME=identity_app` y `DB_PASSWORD` con el valor de
   `IDENTITY_APP_DB_PASSWORD`, y correr el workflow Deploy a mano (`workflow_dispatch`, con el campo sha
   vacío para tomar el último commit de main). El initContainer `migrate` ejecuta las migraciones y el
   callback de permisos como `identity_owner`, y la app arranca como `identity_app`.
5. Verificar:
   - rollout en verde y logs del initContainer `migrate` y de la app;
   - smoke de autenticación, perfil y auditoría;
   - desde un pod temporal, `psql` como `identity_app` comprueba el rechazo de DDL.

Rollback:

Si el primer `migrate` falla antes de que `afterMigrate` haya terminado correctamente alguna vez,
`identity_app` solo tiene `CONNECT` y el código viejo no arranca con él. Antes de ejecutar el rollback,
restaurar `DB_USERNAME=identity_owner` y `DB_PASSWORD` con la contraseña de `identity_owner`.

- **A un commit posterior a #253:** el pipeline quita los initContainers y la app arranca sin migrar.
- **A un commit anterior a #253:** esa versión corre Flyway en el proceso con `DB_USERNAME`
  (`identity_app` si el callback ya terminó correctamente). Como no hay migraciones pendientes,
  Flyway solo valida el historial, y para eso le alcanza `SELECT` en `flyway_schema_history` (§8, P7).
  Si también se quiere volver al usuario único, hay que volver los secretos de identity a `identity_owner`.

## 8. Pruebas y validación

Contra PostgreSQL real, con los tres roles del compose:

- **P1, base vacía y paridad:** el modo solo-migración, como `identity_owner`, aplica V1..V13 y los
  permisos. Después la aplicación arranca con Flyway en el proceso y no encuentra nada pendiente ni
  falla la validación.
- **P2, base existente:** una base en V13 creada por el dueño sin permisos para `identity_app`
  converge al migrar: no aplica versiones nuevas y deja los permisos de §4.
- **P3, operaciones permitidas a `identity_app`:**
  - `SELECT`, `INSERT`, `UPDATE`, `DELETE` y `SELECT ... FOR UPDATE` sobre las tablas de la app;
  - `INSERT` en `admin_audit_logs` (columna identity) y `SELECT` de esa tabla.
- **P4, operaciones rechazadas a `identity_app`:** cada una con `permission denied` u otro error de
  privilegio, no por el trigger:
  - `CREATE TABLE`, `ALTER TABLE`, `DROP TABLE` y `TRUNCATE`;
  - `ALTER TABLE admin_audit_logs DISABLE TRIGGER ALL`;
  - `CREATE ROLE`;
  - `UPDATE`, `DELETE` y `TRUNCATE` en `admin_audit_logs`;
  - `INSERT`, `UPDATE` y `DELETE` en `flyway_schema_history`.
- **P5, objetos nuevos:** una migración de prueba (ubicación solo de tests) que crea una tabla y una
  secuencia queda con los permisos de §4 para `identity_app` al terminar la migración.
- **P6, fallas del callback:** falla con mensaje claro si el rol de la app no existe y si coincide con
  el migrador.
- **P7, rollback a pre-#253:** Flyway en el proceso, configurado solo con `identity_app`, sobre una
  base al día termina bien con cero migraciones aplicadas.
- **P8, modo solo-migración:**
  - termina con código distinto de 0 ante una credencial incorrecta;
  - el log incluye `PSQLException` y SQLState `28P01`, sin contraseña ni mensaje de la excepción;
  - no levanta beans de la aplicación (servidor web, schedulers, bootstrap).
- **Suite existente:** todas las pruebas de integración corren con `identity_app` como usuario de la
  aplicación. `FlywayMigrationIntegrationTest` resetea el esquema con las credenciales del migrador.

Gates (de `AGENTS.md` y `README.md`, en Docker):

- `docker compose run --rm lint`;
- `docker compose run --rm unit-tests` (gate de cobertura del 85%);
- `docker compose run --rm integration-tests`.

En el workflow:

- render con `yq` del Deployment para un deploy normal y para un rollback;
- la validación de secretos probada con combinaciones de variables vacías e iguales;
- `actionlint` y `kubectl apply --dry-run=client` si están disponibles. Si no, se reporta `NOT RUN`.

En udesa-x, `scripts/migracion-rds/test/probar-preparar.sh` comprueba que `identity_app`:

- se conecta a `identity_db`;
- no se conecta a `social_db`;
- no crea bases ni roles;
- no rompe la idempotencia del script.

## 9. Fuera de alcance

- Social y Alembic (`social_owner` sigue siendo dueño y usuario de la app).
- `sslmode=verify-full` y el bundle de CA de RDS.
- Copia de datos desde Neon.
- Un Job de migración separado del Deployment.

## 10. Riesgos

- **Volúmenes locales viejos:** no tienen los roles nuevos. El README explica cómo correr el script
  de init sobre el volumen o recrearlo.
- **El rol falta en RDS:** si alguien carga los secretos antes de crear `identity_app`, el
  initContainer falla con un mensaje claro. Con `Recreate`, el pod anterior ya está abajo, así que
  el orden de §7 es obligatorio.
- **Conexiones:** `identity_owner` tiene un límite de 30. `identity_app` necesita uno que alcance
  para el pool (10 por defecto) más margen.

## 11. Documentación

- `README.md`: roles, variables, compose y despliegue.
- `AGENTS.md`: Flyway corre con su propio usuario; la app no tiene DDL.
- Spec #55, D5: con #253, `identity_app` ya no es dueña de la tabla y el `REVOKE` sí aplica.
- `udesa-x` spec #254:
  - §4: roles `identity_owner` (migrador) e `identity_app`;
  - §5.2: secretos de identity;
  - §7: paso 5;
  - D5: queda cubierta para Identity.

## 12. PRs

1. `udesa-x`: `identity_app` en `preparar-bases.sql`, el workflow y el Job de RDS, su test y el spec
   #254.
2. `identity-service`: este spec, la configuración, el callback, el modo solo-migración, el
   despliegue, las pruebas y la documentación.
