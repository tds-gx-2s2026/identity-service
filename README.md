# Identity Service

[![Cobertura del gate](https://github.com/tds-gx-2s2026/identity-service/raw/badges/coverage.svg)](https://github.com/tds-gx-2s2026/identity-service/actions/workflows/ci.yml)

Microservicio Spring Boot de identidad y autenticacion, respaldado por PostgreSQL.

Para desarrollo, cada integrante del equipo puede ejecutar la aplicacion y
PostgreSQL con Docker Compose siguiendo esta guia. En el entorno desplegado
(EKS, namespace `tds-group-2`) la base es PostgreSQL en Amazon RDS; ver
[Despliegue en Kubernetes](#despliegue-en-kubernetes).

Las reglas para trabajar en el repo están en [AGENTS.md](AGENTS.md).

## Como levantar el proyecto localmente

### Requisitos

- Git.
- Docker Desktop abierto y funcionando.

No hace falta instalar Java, Maven ni PostgreSQL para el flujo con containers.

### Primera instalacion

1. Clonar el repositorio y entrar en su carpeta:

   ```bash
   git clone https://github.com/tds-gx-2s2026/identity-service.git
   cd identity-service
   ```

   Todos los comandos siguientes deben ejecutarse dentro de `identity-service`,
   donde estan `docker-compose.yml` y `mvnw`.

2. Crear la configuracion local a partir del ejemplo:

   ```bash
   cp .env.sample .env
   ```

   En Windows PowerShell, usar:

   ```powershell
   Copy-Item .env.sample .env
   ```

   `.env` contiene valores solamente para desarrollo local y Git lo ignora. No
   se deben subir credenciales reales al repositorio.

   Compose toma de ese archivo `APP_PORT`, las URLs publicas, los datos de
   PostgreSQL, el tamaño del pool, `JWT_SECRET` y la configuracion SMTP. Las URLs
   del ejemplo se derivan de `APP_PORT` y se pueden reemplazar con
   `APP_BASE_URL`, la URL pública del servicio con la que se arman los links de
   los mails de verificación y de recuperación de contraseña. Dentro de la red de Compose, la
   aplicacion usa el host `postgres` y el puerto interno `5432`; `DB_PORT`
   controla el puerto que se publica en la maquina local.

   `MAIL_HOST=host.docker.internal` permite acceder desde el container a un SMTP
   local ejecutandose en la maquina. Si la aplicacion se ejecuta fuera de Docker,
   usar `MAIL_HOST=localhost`. `MAIL_HEALTH_ENABLED=false` evita que un SMTP local
   opcional determine el estado general; puede activarse cuando ese servicio
   este configurado.

3. Construir la imagen y levantar la aplicacion junto con PostgreSQL:

   ```bash
   docker compose up --build --wait
   ```

   Compose espera a que PostgreSQL este saludable antes de iniciar la aplicacion.
   La primera construccion descarga las dependencias de Maven y puede demorar.

4. Comprobar que ambos servicios esten saludables:

   ```bash
   docker compose ps
   curl --fail http://localhost:<APP_PORT>/actuator/health
   ```

   Reemplazar `<APP_PORT>` por el valor configurado en `.env` (`8080` por
   defecto). También se puede consultar el puerto efectivo con
   `docker compose port identity-service 8080`.

   Los servicios `identity-service` y `postgres` deben aparecer con estado
   `healthy`; la respuesta del endpoint debe contener `"status":"UP"`. La API
   queda disponible en `http://localhost:<APP_PORT>`.

En el primer arranque, Flyway crea automaticamente las tablas mediante las
migraciones de `src/main/resources/db/migration`. En los siguientes arranques
solo aplica migraciones nuevas. Hibernate valida que el esquema coincida con las
entidades, pero no modifica tablas.

### Que es Flyway

Flyway es una herramienta que versiona la estructura de la base de datos. Cada
cambio se escribe en un archivo SQL numerado, por ejemplo
`V1__create_identity_schema.sql` o `V2__add_user_avatar.sql`. Al iniciar la
aplicacion, Flyway revisa la tabla `flyway_schema_history` y ejecuta, en orden,
solamente las migraciones que todavia no fueron aplicadas.

Esto permite que todos los integrantes del equipo y los futuros entornos de AWS
tengan exactamente el mismo esquema. Tambien evita depender de
`spring.jpa.hibernate.ddl-auto=update`, que puede modificar tablas
automaticamente y sin dejar un historial claro.

Una migracion que ya fue aplicada no debe editarse. Para cambiar el esquema se
crea un archivo nuevo con la siguiente version (`V2__...sql`, `V3__...sql`, etc.).

### Roles y credenciales de PostgreSQL (#253)

Flyway usa `identity_owner`, dueño de `identity_db`, del esquema `public` y de
sus objetos. No es superusuario ni puede crear bases o roles. La aplicación usa
`identity_app`: puede conectarse, usar `public`, hacer `SELECT`, `INSERT`,
`UPDATE`, `DELETE` y locks de filas en las tablas, y `USAGE`/`SELECT` en secuencias.
No tiene DDL, `TEMP`, administración de roles ni propiedad de objetos. Excepciones:
`admin_audit_logs` solo permite `SELECT`/`INSERT`, y `flyway_schema_history` solo
`SELECT`. Ninguna tabla permite `TRUNCATE`, `REFERENCES` ni `TRIGGER`.

Flyway tiene `public` como esquema explícito y lo crea si falta.
El callback `afterMigrate__application_permissions.sql` revoca y vuelve a dar esa
lista después de cada ejecución de Flyway, incluso sin versiones pendientes.
Cubre una base existente y las tablas/secuencias de migraciones futuras. Falla
antes de revocar si el rol no existe o coincide con el migrador. El placeholder
`spring.flyway.placeholders.application_role` vale `identity_app` por defecto.
Los triggers de V13 conservan la protección de auditoría también para el dueño;
la aplicación además carece de permisos para mutar los logs o desactivar triggers.

| Variable | Local/CI | Kubernetes |
|---|---|---|
| `DATABASE_URL` o `DB_HOST`/`DB_PORT`/`DB_NAME` | Conexión de la aplicación; Flyway deriva la misma URL | `DATABASE_URL` en la app; `SPRING_FLYWAY_URL` en `migrate` |
| `DB_USERNAME` / `DB_PASSWORD` | Credenciales de `identity_app` | Solo contenedor principal |
| `SPRING_FLYWAY_USER` / `SPRING_FLYWAY_PASSWORD` | Credenciales de `identity_owner` | Solo initContainer `migrate` |
| `SPRING_FLYWAY_ENABLED` | `true` por defecto | `false` en el contenedor principal |

Compose usa un superusuario de desarrollo separado, `identity_admin`, y ejecuta
`scripts/postgres/init-roles.sql` al inicializar PostgreSQL. El script es
idempotente; crea los dos roles sin privilegios administrativos, fija un límite
de 30 conexiones por rol (pool de la app: 10 por defecto), cede la propiedad al
migrador y revoca permisos públicos de base/esquema. Los valores de `.env.sample`
y los defaults del compose son exclusivamente de desarrollo. Nunca usar el
administrador en la aplicación ni guardar credenciales reales en Git o logs.

Para conservar un volumen anterior, actualizar las variables de desarrollo de
`.env` al par de roles y recrear el contenedor de PostgreSQL para montar el script.
Después ejecutarlo como el superusuario **actual del volumen** (por ejemplo,
`identity_user` en los volúmenes anteriores):

```bash
docker compose up -d --force-recreate postgres
docker compose exec -T postgres psql -U <administrador-actual> -d <base-local> -f /docker-entrypoint-initdb.d/10-init-roles.sql
docker compose up --build --wait
```

El script también transfiere los objetos existentes a `identity_owner`. Si no se
necesitan conservar datos, recrear con `docker compose down -v` y
`docker compose up --build --wait` (borra datos y volúmenes locales).

Fuera de Docker, exportar `SPRING_FLYWAY_USER` y `SPRING_FLYWAY_PASSWORD` en el
entorno del proceso, además de las variables de conexión de la app, antes de
usar `./mvnw spring-boot:run` o los tests de integración. No configurar un usuario
Flyway vacío: en Boot 4.1 genera una conexión con usuario vacío.

### Uso diario

Despues de la primera instalacion alcanza con ejecutar, desde la carpeta del
repositorio:

```bash
docker compose up --wait
```

Para reconstruir la imagen despues de cambiar el codigo:

```bash
docker compose up --build --wait
```

Para seguir los logs de la aplicacion:

```bash
docker compose logs --follow identity-service
```

Para detener la aplicacion y PostgreSQL sin borrar sus datos:

```bash
docker compose stop
```

Quien prefiera ejecutar la aplicacion fuera de Docker necesita Java 17. Con
PostgreSQL levantado mediante `docker compose up -d postgres`, puede usar:

```bash
./mvnw spring-boot:run
./mvnw test
```

### Consumir endpoints privados

Despues de iniciar sesion, enviar el access token en cada request protegido:

```bash
curl http://localhost:8080/ruta-privada \
  -H "Authorization: Bearer <access-token>"
```

El access JWT contiene `sub` (usuario), `sid` (sesion autenticada), `role`, `iat`
y `exp`. El servicio valida la firma, la expiracion, que el usuario siga activo
y que la fila correspondiente de `auth_sessions` no este revocada. Usa el rol
actual de la base, no el valor del claim, para autorizar. Un endpoint privado
responde `401 Unauthorized` si el header falta, el token es invalido o vencido,
el usuario ya no esta activo o la sesion fue revocada. `lockedUntil` solamente
bloquea nuevos intentos de login o cambio de password; no revoca sesiones.

Los servicios consumidores no comparten `JWT_SECRET`: por cada request
autenticada reenvian el Bearer a:

```text
POST /auth/validate
Authorization: Bearer <access-token>
```

Una respuesta `200` usa `Cache-Control: no-store` y devuelve solamente `sub`,
`role` y `sid`. Tokens invalidos, vencidos, legacy sin `sid`, sesiones revocadas
o usuarios no activos devuelven un `401` generico. Una falla de persistencia que
impide validar confiablemente devuelve `503`.

`POST /auth/logout`, con el mismo header y sin body, revoca solamente la sesion
actual y sus refresh tokens, y responde `204`. Cambio/reset de password,
soft-delete y suspension revocan todas las sesiones del usuario. Los refresh
tokens anteriores a la migracion `V4` exigen un nuevo login porque no existe una
asociacion de sesion retroactiva confiable.

### Perfiles públicos para composición de Feed

`POST /internal/users/profiles` recibe
`{"ids":["uuid"]}` (máximo 100). Devuelve únicamente `id`, `username`,
`displayName`, `avatarUrl` e `isPrivate` de cuentas activas; nunca expone email
ni estado de seguridad. `isPrivate` conserva el valor real de la cuenta y es
`false` por defecto. Post-service utiliza este contrato después de obtener de
Social la lista de autores que el viewer está autorizado a ver y para filtrar en
lote las respuestas de cuentas protegidas.

### Resolución de menciones (udesa-x#108)

```text
POST /internal/users/by-usernames
X-Internal-Api-Key: <INTERNAL_API_KEY>
{ "usernames": ["@Ana_h", "@noexiste"] }
-> 200 [{ "id": "<uuid>", "username": "@ana_h" }]
```

Post-service la llama al crear un post para resolver los `@handles` mencionados
(ver `post-service/docs/specs/108-menciones.md`, D5). El match es por
`username_normalized`, case-insensitive y con o sin `@` inicial, en una sola
consulta para todo el lote. Devuelve solo cuentas `ACTIVE`, con su `username`
canónico (el mismo que expone `/internal/users/profiles`); los handles
desconocidos o de cuentas no activas se omiten sin error. Un body ausente, que no
sea una lista, vacío, con elementos vacíos o con más de 10 handles responde `400`.
Sin la API key, `401`.

### Privacidad para servicios internos

```text
GET /internal/users/{id}
```

Devuelve `{ id, isPrivate }` para que otros servicios (por ejemplo
`social-service`) consulten si una cuenta es privada sin exponer el perfil
completo. `isPrivate` es `false` por defecto (las cuentas nacen públicas).
Un usuario inexistente, suspendido o eliminado responde `404`. La misma
semántica aplica a `GET /internal/users/{id}/profile`. Este mapeo es específico
de estas proyecciones internas: no cambia cómo el resto de los endpoints de
Identity representa esas condiciones.

### Preferencias de mensajes directos (#135)

```text
GET /internal/users/{id}/dm-preferences
```

Lo consulta messaging-service, con `X-Internal-Api-Key`, para decidir si alguien
sin follow mutuo puede escribirle a este usuario. Devuelve
`{ "allowDmsFromAnyone": false }` y, como las proyecciones de arriba, `404` para
una cuenta inexistente, suspendida o eliminada. La preferencia "permitir mensajes
de cualquiera" es de [#81](https://github.com/tds-gx-2s2026/udesa-x/issues/81) y
todavía no existe, así que por ahora siempre es `false` y solo rige el follow
mutuo. Cuando se haga #81, cambia de dónde sale el valor y no el contrato.

### Cuenta en revisión (#133)

```text
POST /internal/users/{id}/under-review
```

Social-service la llama cuando un usuario acumula denuncias de cinco cuentas
distintas. Pasa una cuenta `ACTIVE` con rol `USER` al estado `UNDER_REVIEW` y
revoca todas sus sesiones y refresh tokens, así que el access token vigente deja
de validar en el request siguiente. Responde `204` sin body y es idempotente: una
cuenta ya en revisión, suspendida o eliminada queda como está, y una cuenta
`MODERATOR` o `SUPERADMIN` tampoco cambia (sus denuncias quedan en social-service
para el backoffice). Un usuario inexistente responde `404`. Mientras dure la
revisión la cuenta no puede iniciar sesión ni renovar la sesión, y las proyecciones
internas la tratan como no activa (`404`).

```text
POST /internal/users/{id}/review-cleared
```

Social-service la llama al resolver un caso de denuncias (#56). Pasa una cuenta
`UNDER_REVIEW` a `ACTIVE`; una cuenta en cualquier otro estado, incluida
`DELETED`, queda como está. Responde `204` sin body, un usuario inexistente
responde `404` y social-service trata ambos como éxito. Las sesiones revocadas al
entrar en revisión no reviven: el usuario tiene que iniciar sesión de nuevo.

Todas las rutas `/internal/**` requieren el header `X-Internal-Api-Key` con el
valor configurado en `INTERNAL_API_KEY`. Si la variable falta, está vacía o el
header no coincide, Identity responde `401`; nunca acepta un Bearer de usuario
como reemplazo. Cada servicio consumidor debe recibir la misma credencial por
su entorno y no debe versionarla ni exponerla al cliente mobile.


### Eliminación de cuenta y propagación

`DELETE /users/me` exige la contraseña actual, marca la cuenta como `DELETED`,
revoca todas las sesiones y refresh tokens, y registra `deleted_at`. A partir de
ahí el usuario no puede volver a iniciar sesión ni renovar la sesión.

Como la baja también tiene que reflejarse en el grafo social, en las
publicaciones y en los mensajes directos, Identity avisa por HTTP a los otros
tres servicios:

- `POST {SOCIAL_SERVICE_URL}/internal/users/{id}/deleted`
- `POST {POST_SERVICE_URL}/internal/users/{id}/deleted`
- `POST {MESSAGING_SERVICE_URL}/internal/users/{id}/deleted`, que borra todos
  los mensajes del usuario (#135)

Los avisos van con `X-Internal-Api-Key` y se emiten **después** de que la baja
commiteó, nunca dentro de su transacción. Si un destino está caído, la baja
queda firme igual y el usuario recibe una respuesta exitosa: un servicio ajeno
no puede revertir la eliminación de una cuenta. Cada fallo se registra como
`WARN` saneado con plantilla, logger y tipo de excepción. El cliente HTTP aplica timeouts de conexión
y lectura para que un destino que acepta la conexión pero no responde tampoco
bloquee indefinidamente la baja ni el barrido.

Lo que no se pudo entregar lo repara un barrido periódico que reintenta sólo los
destinos pendientes, apoyándose en `social_propagated_at`, `post_propagated_at`
y `messaging_propagated_at`. Las tres operaciones remotas son idempotentes, así que reintentar es inofensivo.

Las cuentas que ya estaban en `DELETED` antes de esta migración reciben un
`deleted_at` de backfill. Ese valor es una **línea de base para la
reconciliación, no la fecha histórica real de la baja**.

Variables relacionadas:

- `POST_SERVICE_URL`: URL base de post-service (por defecto,
  `http://localhost:3000`).
- `MESSAGING_SERVICE_URL`: URL base de messaging-service (por defecto,
  `http://localhost:8010`; en Kubernetes, `http://messaging-service:8000`).
  La migración V14 marca como propagadas las cuentas eliminadas antes de ella:
  messaging-service no existía, así que no tienen mensajes que borrar.
- `HTTP_CLIENT_CONNECT_TIMEOUT_MS`: máximo para establecer cada conexión HTTP
  saliente (por defecto, `1000`).
- `HTTP_CLIENT_READ_TIMEOUT_MS`: máximo de espera de la respuesta de cada
  servicio (por defecto, `2000`).
- `DELETION_RECONCILE_INTERVAL_MS`: período del barrido en milisegundos (por
  defecto, `60000`).
- `DELETION_RECONCILE_ENABLED`: permite apagar el barrido (por defecto, `true`).
  Los tests lo desactivan para que el scheduler no interfiera entre contextos.

### Cambio de privacidad y propagación

`PATCH /users/me/privacy` permite modificar la privacidad de la cuenta (`isPrivate`).
Ante un pase de privada a pública, el cambio se confirma y persiste de forma inmediata
en Identity, respondiendo `200` con el estado persistido (`isPrivate=false`),
independientemente del estado de `social-service`. La llamada remota a Social
(`POST {SOCIAL_SERVICE_URL}/internal/users/{id}/accept-pending-follows`) ocurre
**después** de confirmar la transacción local, nunca dentro de ella.

Si Social responde exitosamente (2xx), la marca de propagación se limpia. Si Social está caído,
devuelve 5xx o excede el timeout, la privacidad permanece confirmada como pública en Identity,
se registra un `WARN` y el estado pendiente queda registrado en la columna
`pending_follows_sync_requested_at`.

Un barrido periódico de reconciliación reintenta la aceptación de follows para todas las
cuentas activas y públicas que tengan la marca pendiente, sin límite de reintentos
(el endpoint en Social es idempotente). Si la cuenta vuelve a ser privada antes de que
Social responda, la marca se limpia inmediatamente (`pending_follows_sync_requested_at = NULL`),
evitando que el barrido acepte solicitudes creadas mientras la cuenta volvió a ser privada.

Carrera residual (aceptada): existe una pequeña ventana de tiempo durante la llamada remota en
la que si la cuenta pasa a privada y un tercero envía una solicitud, dicha solicitud podría ser
aceptada si el `accept-pending-follows` todavía estaba en curso. Cerrar esta ventana exigiría
bloquear la fila durante la llamada remota, lo cual se descarta para evitar retener conexiones.

La entidad `User` usa `@DynamicUpdate`: cada `UPDATE` escribe sólo las columnas modificadas. Así, una escritura concurrente sobre otro campo del usuario (por ejemplo, subir el avatar) que había leído el usuario antes de un cambio a privada no vuelve a dejar `is_private=false` ni la marca pendiente.

Variables relacionadas:

- `PRIVACY_RECONCILE_INTERVAL_MS`: período del barrido de reconciliación en milisegundos (por defecto, `60000`).
- `PRIVACY_RECONCILE_ENABLED`: permite habilitar o deshabilitar el barrido periódico (por defecto, `true`).
  Los tests lo desactivan (`false`) para evitar interferencias entre contextos.

### Problemas comunes

- `no configuration file provided`: la terminal no esta ubicada dentro de la
  carpeta `identity-service`.
- `identity-service` no aparece como `healthy`: revisar
  `docker compose logs identity-service` y comprobar las variables de `.env`.
- PostgreSQL no aparece como `healthy`: comprobar que Docker Desktop este
  abierto y revisar `docker compose logs postgres`.
- El puerto `5432` ya esta ocupado: detener el PostgreSQL local u otro
  contenedor que este usando ese puerto.
- El puerto configurado en `APP_PORT` ya esta ocupado: cerrar la otra instancia
  que lo usa o elegir otro valor en `.env`.

### Reiniciar la base local

Si la base local fue creada por una version anterior que usaba
`spring.jpa.hibernate.ddl-auto=update`, Flyway encontrara un esquema con tablas
pero sin el historial de migraciones y la aplicacion no podra arrancar. Para
esta primera adopcion de Flyway no se conservan esas bases locales: hay que
eliminar el volumen y dejar que `V1__create_identity_schema.sql` recree el
esquema.

El siguiente comando elimina todas las cuentas, tokens, imagenes y demas datos
locales, y recrea la base desde las migraciones:

```bash
docker compose down -v
docker compose up --build --wait
```

No usar `down -v` si se necesitan conservar los datos locales.

## Testing y pipeline de CI

El proyecto separa los tests en dos suites que corren por vias distintas y
cumplen objetivos distintos:

- **Unit tests**: rapidos y herméticos. No necesitan PostgreSQL, Docker ni
  ningun servicio externo. Cubren la logica de negocio (services y reglas de
  dominio) con Mockito o instanciacion directa.
- **Integration tests**: levantan el contexto de Spring contra un **PostgreSQL
  real** y ejecutan las **migraciones Flyway**. Verifican que las piezas
  funcionen juntas (persistencia, seguridad HTTP, concurrencia).

La separacion se hace con la anotacion `@Tag("integration")` de JUnit 5. Maven
corre los unit tests en la fase `test` (plugin Surefire) y los integration en la
fase `verify` (plugin Failsafe).

### Reproducir lo que corre CI (via containerizada)

CI no ejecuta Maven en el host: orquesta Docker y corre cada comando **dentro de
un contenedor** Maven/JDK 17 definido en `docker-compose.yml`. Los mismos
comandos se pueden correr localmente y dan el mismo resultado. Solo hace falta
Docker; no es necesario tener Java ni Maven instalados.

```bash
# Todo junto: build + unit + integration + gate de cobertura
docker compose run --rm tests

# Solo unit tests + gate de cobertura (sin base de datos)
docker compose run --rm unit-tests

# Solo integration tests, contra un PostgreSQL real levantado por Compose
docker compose run --rm integration-tests

# Lint: formato (Spotless) + reglas de codigo (Checkstyle)
docker compose run --rm lint

# Aplicar el formato si `lint` falla por formato (reescribe los archivos)
docker compose run --rm lint-fix
```

`integration-tests` depende del servicio `postgres` y espera a que este
saludable antes de arrancar; los tests lo alcanzan por el nombre de servicio
`postgres` dentro de la red de Compose (no por `localhost`).

### Alternativa sin contenedor (requiere Java 17 y Maven wrapper)

Util para iterar rapido en el IDE. Los unit tests no necesitan nada externo:

```bash
./mvnw test                      # unit tests + gate de cobertura
```

Los integration tests necesitan un PostgreSQL accesible. Levantarlo con Compose
y correr solo la suite de integracion:

```bash
docker compose up -d postgres
./mvnw verify -DskipUnitTests=true   # solo integration tests
```

Por defecto la aplicación conecta a `localhost:5432` como `identity_app`.
Exportar `SPRING_FLYWAY_USER`/`SPRING_FLYWAY_PASSWORD` del migrador y las variables
`DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` (o `DATABASE_URL`).
Toda la suite de integración usa el rol restringido. Las pruebas que preparan
esquemas o triggers usan la conexión de Flyway únicamente para ese DDL. Failsafe
conserva hasta ocho contextos de Spring en caché para no agotar las 30 conexiones
del rol con los pools acumulados.

### Lint y formato

El lint tiene dos partes, las dos como plugins de Maven en el `pom.xml`:

- **Spotless** verifica el **formato** con Palantir Java Format (4 espacios),
  quita imports sin usar y ordena los imports. `./mvnw spotless:apply` lo
  arregla solo; conviene correrlo antes de pushear.
- **Checkstyle** verifica **reglas de codigo** que el formateador no ve: `if`
  sin llaves, catch vacios, imports con `*`, `equals` sin `hashCode`,
  comparar strings con `==`, nombres, etc. Las reglas estan en
  `config/checkstyle/checkstyle.xml`; no incluye reglas de formato, para no
  chocar con Spotless.

```bash
./mvnw spotless:check checkstyle:check   # lo mismo que el job `lint` de CI
./mvnw spotless:apply                    # aplicar el formato
```

### Cobertura y gate del 85%

JaCoCo mide la cobertura de los **unit tests** (no de los integration, para no
inflar el numero). El build **falla** si la cobertura de instrucciones de la
logica de negocio queda por debajo del **85%**. El gate excluye codigo sin
logica unit-testeable —el bootstrap de Spring, los DTOs, los controllers (capa
HTTP fina, cubierta por slice e integration tests) y los adapters de I/O
(`LocalImageStorage`, `Smtp*`)— pero el reporte HTML sigue mostrando todas las
clases.

Tras correr los unit tests, el reporte queda en:

```text
target/site/jacoco/index.html
```

### Pipeline en GitHub Actions

El workflow `.github/workflows/ci.yml` corre en cada **Pull Request** y en cada
**push a `main`**, con tres jobs en paralelo:

- **Lint + format** — corre `lint` (Spotless + Checkstyle). No compila ni
  necesita base de datos, asi que falla rapido.
- **Unit tests + coverage gate** — corre `unit-tests` y publica el reporte de
  cobertura (JaCoCo) y los resultados de Surefire como artifacts.
- **Integration tests** — corre `integration-tests` contra PostgreSQL real y
  publica los reportes de Failsafe.

Ambos jobs suben sus reportes con `if: always()`, de modo que quedan
disponibles como artifacts de la corrida **incluso cuando el pipeline falla**.

En cada push a `main` que pasa el gate, un tercer job, **Coverage badge**,
publica en la rama `badges` el badge del principio de este README. Muestra el
número del gate, el mismo que imprime el resumen del job: instrucciones
cubiertas de la lógica de negocio, con las mismas exclusiones que
`jacoco:check`. Lo calcula `.github/scripts/jacoco-gate-coverage.sh`. Es el
único job con permiso de escritura, y los PRs no actualizan el badge
(udesa-x#220). Los scripts del badge tienen tests (`.github/scripts/*.test.sh`)
que corren en el job unit de cada PR.

`main` debe configurarse con proteccion de rama exigiendo que los tres checks
—*Lint + format*, *Unit tests + coverage gate* e *Integration tests*— pasen antes de poder
mergear (**Settings → Branches** en GitHub; requiere permisos de admin de la
organizacion y no lo resuelve el workflow por si solo).

## Observabilidad (#288)

Apagada por defecto: sólo `OTEL_ENABLED=true` crea los SDKs y exporta por
OTLP HTTP/protobuf. Sigue el [ADR 0009 de udesa-x](https://github.com/tds-gx-2s2026/udesa-x/blob/main/docs/adr/0009-observabilidad-en-grafana-cloud.md).
Usa observaciones nativas de Spring MVC/RestTemplate y Micrometer Tracing con
bridge OTel, sin Java agent. JDBC registra ejecuciones sin capturar SQL ni
parámetros; evita incorporar la librería JDBC de OTel, publicada sólo como alpha.

Variables: `OTEL_EXPORTER_OTLP_ENDPOINT` (base HTTPS sin credenciales, query ni
fragmento), `OTEL_EXPORTER_OTLP_AUTHORIZATION` (`Basic <base64>`),
`OTEL_TRACES_SAMPLER_ARG` (0–1, default 1), `OTEL_DEPLOYMENT_ENVIRONMENT`
(default `production`) y `APP_VERSION` (default `unknown`). Configuración inválida
con telemetría habilitada impide arrancar sin imprimir sus valores. El deploy
inyecta endpoint y autorización desde Secret; nunca se versionan credenciales.

Emite spans SERVER/CLIENT y PostgreSQL correlacionados por W3C TraceContext,
sin baggage; contador `http.server.requests` e histograma
`http.server.request.duration` en segundos por método, plantilla y status.
Reemplaza el timer HTTP exportable de Micrometer para evitar colisiones.
Los 401/403 previos a MVC usan `unmatched`; `/actuator/health` queda excluido.
Los mismos registros JSON saneados van a stdout y, cuando está habilitado, OTLP.
El registro de finalización HTTP conserva su contrato. Los demás logs contienen
`timestamp`, `level`, `service`, `msg`, `logger` y `trace_id`/`span_id` si hay span activo.
`msg` es la plantilla sin interpolar de la aplicación; terceros y mensajes nulos usan
`Framework log` para descartar datos ya interpolados (por ejemplo errores JDBC).
Si hay excepción, `error_type` incluye hasta cinco clases de afuera hacia la causa raíz,
separadas por ` > `, y `error_code` el primer SQLState válido de la cadena real, si existe.
Nunca se registran argumentos, MDC arbitrario, mensajes ni stacks de excepciones,
bodies, headers, query, emails, tokens o contraseñas, tampoco con telemetría apagada.
Los logs internos del SDK y su transporte siguen excluidos para evitar el loop de exportación.
SQL a stdout está desactivado. Ver [spec de logs saneados](docs/specs/288-logs-saneados.md).
`X-Request-Id` acepta UUIDs, se devuelve y propaga a los servicios salientes.
Colas de 512, lotes de 64, timeout de 3 s y cierre total acotado a 5 s;
una caída del destino pierde telemetría sin afectar el request de negocio.

## Despliegue en Kubernetes

El servicio corre en el cluster EKS `tds-cluster` (namespace `tds-group-2`). Los
manifiestos viven en `k8s/` y los aplica el pipeline de CD: `configmap.yaml`,
`secret.template.yaml` (renderizado con `envsubst` desde GitHub Secrets),
`deployment.yaml` y `service.yaml`. El namespace, el Ingress y el ServiceAccount
de S3 viven en [`udesa-x/k8s/`](https://github.com/tds-gx-2s2026/udesa-x/tree/main/k8s)
y los aplica un docente.

- **Imagen**: `172786533418.dkr.ecr.us-east-2.amazonaws.com/tds-group-2/identity-service:latest`
  con `imagePullPolicy: Always`; el pipeline además pushea el SHA del commit como tag.
- **Base de datos**: PostgreSQL 18 en Amazon RDS (`tds-group-2-db`, privada,
  en la VPC del cluster), base `identity_db` con dos usuarios: `identity_owner`
  (dueño del esquema y objetos, usado por el initContainer `migrate`) e `identity_app`
  (restringido, usado por la aplicación)
  ([udesa-x#254](https://github.com/tds-gx-2s2026/udesa-x/blob/main/docs/specs/254-migracion-rds.md) y
  [udesa-x#253](https://github.com/tds-gx-2s2026/udesa-x/blob/main/docs/specs/253-credenciales-flyway-y-aplicacion.md)).
  `DATABASE_URL`, `DB_USERNAME` y `DB_PASSWORD` son GitHub Secrets de la app
  (`identity_app`). `DB_MIGRATION_USERNAME` y `DB_MIGRATION_PASSWORD` son los del
  migrador (`identity_owner`): el Secret suma `db-migration-username` y
  `db-migration-password`, referenciados solo por el initContainer `migrate`.
  La aplicación recibe `SPRING_FLYWAY_ENABLED=false`. El administrador de RDS
  nunca llega a ninguno de los contenedores. La URL usa `sslmode=verify-full`:
  además de cifrar, comprueba que el servidor es la instancia RDS, contra las CA
  de us-east-2 que la imagen trae en `/app/certs/rds-us-east-2-bundle.pem`
  (`config/rds/` en el repo):

  ```text
  jdbc:postgresql://tds-group-2-db.cze2woweg3po.us-east-2.rds.amazonaws.com:5432/identity_db?sslmode=verify-full&sslrootcert=/app/certs/rds-us-east-2-bundle.pem
  ```

  El bundle sale de `https://truststore.pki.rds.amazonaws.com/us-east-2/us-east-2-bundle.pem`.
  `RdsCaBundleTest` falla si deja de incluir la CA vigente de la instancia
  (`rds-ca-rsa4096-g1`) o si incluye CA de otras regiones.
- **SMTP**: Gmail (`smtp.gmail.com:587`, STARTTLS) con la cuenta
  `tds.g2.2s2026.noreply@gmail.com`; la App Password va en el GitHub Secret
  `MAIL_PASSWORD`.
- **Media**: S3 (bucket `tds-group-2-assets`, prefijo `identity/`) con
  credenciales de IRSA a través del ServiceAccount `tds-group-2-s3-sa`.
- **Probes**: `startupProbe` TCP de hasta 150 s (el proceso de Spring tarda ~1 min
  con 0.5 CPU), liveness TCP y readiness sobre `/actuator/health` con
  `timeoutSeconds: 3`.
- **Recursos**: requests `100m / 128Mi`, limits `500m / 512Mi`, con
  `-XX:MaxRAMPercentage=60.0` para que la JVM dimensione el heap contra el límite
  del contenedor.

Cada cambio futuro del esquema debe agregarse como una nueva migracion (`V2__...sql`,
`V3__...sql`, etc.); una migracion ya aplicada no se edita.

### Migración, rollout y rollback (#253)

`migrate` usa la misma imagen y jar que la app, incluyendo la migración Java V11
que depende de Spring. Su comando es:

```bash
java -Dloader.main=com.udesax.identity_migration.MigrationApplication -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
```

Carga la autoconfiguración de DataSource y Flyway y las mismas propiedades
`spring.flyway.*`, ubicaciones, placeholders y callbacks. No escanea componentes:
no inicia web, JPA, schedulers, reconciliadores, bootstrap, mail ni S3. Cierra el
contexto y sale 0 al terminar; una falla sale con error y queda en los logs.
El deploy valida secretos faltantes y usuarios iguales antes de aplicar
manifiestos. Ante fallo, muestra logs tanto de la app como de `migrate`.

**Orden seguro en producción; cada paso requiere autorización explícita:**

1. Crear `identity_app` en RDS: mergear la unidad de `udesa-x#253`, cargar `IDENTITY_APP_DB_PASSWORD` en
   `udesa-x` y correr `RDS - preparar bases`.
2. En identity-service, cargar únicamente `DB_MIGRATION_USERNAME=identity_owner` y `DB_MIGRATION_PASSWORD`
   con el valor de `IDENTITY_DB_PASSWORD`; el código viejo en ejecución los ignora y sigue usando
   `DB_USERNAME`/`DB_PASSWORD` (`identity_owner`).
3. Mergear el PR de identity-service. El deploy automático frena en la validación de credenciales
   porque `DB_USERNAME` todavía es igual a `DB_MIGRATION_USERNAME`, por lo que no aplica manifiestos y
   el pod viejo sigue arriba.
4. Cambiar en identity-service los secretos `DB_USERNAME=identity_app` y `DB_PASSWORD` con el valor de
   `IDENTITY_APP_DB_PASSWORD`, y correr el workflow Deploy a mano (`workflow_dispatch`, sha vacío).
   El initContainer `migrate` ejecuta las migraciones y concede permisos como `identity_owner`, y el
   contenedor de la aplicación arranca como `identity_app`.
5. Verificar rollout y logs de `migrate` y de la app; smoke de autenticación, perfil y auditoría; desde
   un pod temporal con `psql` como `identity_app`, comprobar que `CREATE TABLE` se rechaza por
   privilegios. Registrar esa evidencia después del merge; la validación del entorno desplegado de CA.7
   queda pendiente.

En un rollback el pipeline quita los initContainers y no exige secretos del
migrador. Una versión posterior a #253 arranca sin Flyway; una anterior usa
`identity_app` si `afterMigrate` ya terminó correctamente, para validar el historial
ya actualizado, con `SELECT` en `flyway_schema_history` y sin migraciones pendientes.
Si se vuelve también al usuario único, hay que restaurar los secretos a `identity_owner`.

Si el primer `migrate` falla antes de que `afterMigrate` haya terminado correctamente alguna vez,
`identity_app` solo tiene `CONNECT` y el código viejo no arranca con él. Antes de ejecutar el rollback,
restaurar `DB_USERNAME=identity_owner` y `DB_PASSWORD` con la contraseña de `identity_owner`.

## API de cuenta y perfil

Los endpoints de cuenta requieren `Authorization: Bearer <access-token>` y toman el
usuario exclusivamente del JWT:

- `GET /users/me`: perfil propio.
- `PATCH /users/me`: edita `username`, `displayName` y `bio` (máximo 160 caracteres).
- `DELETE /users/me`: soft-delete confirmado con `{ "password": "..." }` y revocación
  de todas las sesiones.
- `PUT /users/me/password`: cambia la contraseña actual, revoca todas las sesiones y
  envía una notificación de seguridad.
- `PUT/DELETE /users/me/avatar`: sube o elimina el avatar (JPG/PNG, máximo 5 MB).
- `PUT/DELETE /users/me/header`: sube o elimina la portada (JPG/PNG, máximo 10 MB).

La edición de perfil conserva acentos, ñ y otros caracteres Unicode mediante escape
HTML con UTF-8. Los caracteres de marcado (`&`, `<`, `>`, comillas) mantienen el escape
existente; los clientes muestran los campos como texto, sin interpretar HTML.
Flyway V11 repara automáticamente las entidades con nombre de caracteres no ASCII
guardadas por la edición anterior en `display_name` y `bio`, sin desescapar marcado,
referencias desconocidas, numéricas o entidades anidadas. Los handles son ASCII y no
requieren reparación. No hay metadatos que distingan una entidad literal escrita por
el usuario de una producida por el bug: V11 aplica la reparación a las referencias
conocidas no ASCII de ambos campos. Se ejecuta una vez al arrancar con la nueva versión.

`POST /auth/login` recibe `{ identifier, password }` donde `identifier` puede ser el email
o el username (con o sin `@`, sin distinguir mayúsculas). Cuando rechaza una cuenta
pendiente de verificación responde `403`
con `code: "EMAIL_NOT_VERIFIED"`. Los clientes deben decidir el flujo de reenvío por
ese código estable y usar `error` únicamente como texto para mostrar.
Una cuenta eliminada (`DELETE /users/me`) se trata como inexistente: `/auth/login` y
`/auth/admin/login` responden `401` `"Credenciales inválidas"` sin mirar lockout ni
contraseña (no cuenta intentos), `/auth/refresh` responde `401` como cualquier refresh
revocado, y `/auth/forgot-password` y `/auth/resend-verification` no le mandan mail.
`403 "Cuenta suspendida"` queda solo para cuentas suspendidas.
Una cuenta en revisión por denuncias (`UNDER_REVIEW`, ver "Cuenta en revisión") recibe,
tras la contraseña correcta, `403` con `code: "ACCOUNT_UNDER_REVIEW"` y
`error: "Tu cuenta está en revisión"` en `/auth/login`, `/auth/admin/login` y
`/auth/refresh`.

### Verificación de email

- `POST /auth/verify-email?token=`: endpoint para clientes de API y mobile. Responde JSON
  `{"message":"Email verificado correctamente"}` (200), o JSON de error (`400` con `"error"`
  si el token no es válido o expiró; `503` si la persistencia no está disponible).
- `GET /auth/verify-email?token=`: endpoint para el enlace abierto desde el navegador. En los casos documentados responde
  `text/html;charset=UTF-8` con cabeceras `Cache-Control: no-store` y `Referrer-Policy: no-referrer`.
  - Éxito (token válido): responde `200` con la página de confirmación.
  - Token inválido o ya utilizado: responde `400` con una página legible en español que explica que
    el enlace no es válido o ya fue usado, e indica cómo iniciar sesión o pedir un nuevo mail.
  - Token expirado: responde `400` con una página legible en español con instrucciones para solicitar un nuevo enlace desde la aplicación.
  - Token faltante o vacío: responde `400` con una página legible en español indicando que el enlace está incompleto.
  - Indisponibilidad de persistencia: responde `503` con una página en español solicitando reintentar en unos minutos.
  - Por seguridad (prevención de XSS y fuga de información), ningún valor recibido por query ni mensaje crudo de error del backend se interpola en el HTML.

### Restablecer contraseña desde el navegador (#234)

El link del mail de "Olvidé mi contraseña" abre una página servida por Identity, así
que funciona en cualquier cliente de mail y sin instalar una build nativa de la app.
Todas las respuestas son `text/html;charset=UTF-8` con `Cache-Control: no-store`,
`Referrer-Policy: no-referrer` (el token viaja en la URL) y un
`Content-Security-Policy` restrictivo (sin recursos externos, sin iframes, el
formulario solo se envía al mismo origen). Son rutas anónimas, como `/auth/verify-email`.

- `GET /auth/reset-password?token=`: valida el token sin consumirlo. Si está vigente
  responde `200` con el formulario de nueva contraseña y su confirmación (el token va
  en un campo oculto, escapado). Token inválido o ya usado, vencido o faltante: `400`
  con una página que explica el error y cómo pedir otro desde la app ("Olvidé mi
  contraseña"); base no disponible: `503`.
- `POST /auth/reset-password` con `application/x-www-form-urlencoded`
  (`token`, `newPassword`, `confirmNewPassword`): lo envía el formulario. Usa el mismo
  `PasswordResetService` que el endpoint JSON, así que se respetan los CA de #10
  (token de 10 minutos y un solo uso, política de contraseñas, distinta de la actual,
  revoca todas las sesiones). Éxito: `200` con "Tu contraseña se actualizó". Campos
  vacíos, confirmación distinta, contraseña débil o igual a la actual: `400` con el
  formulario y el mensaje (el token no se consume). Token inválido, usado o vencido:
  `400` con la página de error.
- `POST /auth/reset-password` con JSON sigue igual para mobile (`{ token, newPassword,
  confirmNewPassword }` → JSON): Spring elige el handler por `Content-Type`.

El formulario apunta a la ruta relativa `reset-password`, que resuelve a
`/api/identity/auth/reset-password` detrás del API Gateway y a `/auth/reset-password`
en local, sin configuración extra. El Gateway ya publica el `POST`; para que el link
funcione en el entorno tiene que publicar también, como ruta anónima,
`GET /api/identity/auth/reset-password` (igual que `GET /api/identity/auth/verify-email`).

`POST /auth/admin/login` es el login del backoffice (`{ identifier, password }`, misma
forma que `/auth/login`), reservado a cuentas con rol `MODERATOR` o `SUPERADMIN`:

- Credenciales incorrectas devuelven el mismo `401` genérico que el login móvil.
- Con contraseña correcta pero rol `USER`, devuelve `403` (`"Acceso restringido a
  administradores"`) sin emitir tokens. Ese rechazo no cuenta como intento fallido,
  porque las credenciales eran válidas.
- El lockout de este endpoint es independiente del login móvil: bloquea la cuenta
  30 minutos tras 3 intentos de contraseña incorrecta (contra 15 minutos tras 5
  intentos en `/auth/login`), usando contadores propios (`admin_failed_login_attempts`
  / `admin_locked_until`) para no compartir estado entre ambos flujos de login.
- El JWT emitido ya incluye el claim `role`, igual que en el login móvil (ver
  `AccessValidationResponse` de `POST /auth/validate`).

Este endpoint expone el contrato de backend de la historia de administradores; el
ruteo exclusivo por API Gateway y la restricción de origen quedan a cargo de esa
capa (ver issue de alineación de Gateway).

Las imágenes se validan por su firma binaria y se transfieren al storage mediante streams, sin cargar la imagen completa en memoria (con S3 se envían con largo conocido).

El almacenamiento se configura mediante `MEDIA_STORAGE` (spec #222):
- `local` (por defecto): guarda los archivos en el disco local bajo `MEDIA_ROOT`
  (por defecto `./data/media`).
- `s3`: guarda, lee y borra objetos en un bucket privado de AWS S3 detrás de la
  interfaz `ImageStorage`. Autentica mediante la cadena de credenciales por defecto
  del SDK de AWS (IRSA en EKS vía ServiceAccount y `sts`, sin credenciales estáticas ni access keys).

Variables de configuración de S3 (`app.media.s3.*`):
- `MEDIA_S3_BUCKET`: nombre del bucket S3 (obligatorio cuando `MEDIA_STORAGE=s3`).
- `MEDIA_S3_PREFIX`: prefijo de objetos en el bucket (por defecto `identity/`). No
  puede estar vacío, no puede comenzar con `/`, ni contener segmentos `..`; se normaliza
  con `/` final. La clave almacenada en base de datos (`avatarKey`, `headerKey`) no
  incluye el prefijo.
- `AWS_REGION`: región AWS (obligatoria con `s3`, ej. `us-east-2`).
- `MEDIA_S3_ENDPOINT`: endpoint override opcional para desarrollo local o emuladores
  (URI `http` o `https` válida).
- `MEDIA_S3_FORCE_PATH_STYLE`: `true` o `false` (por defecto `false`).

Cualquier valor inválido impide el arranque del servicio informando el nombre de
la variable infractora.

Ciclo de vida y limpieza transaccional (D8, D10):
- Al actualizar foto de perfil o portada, el nuevo objeto se sube y se programa su
  borrado en caso de rollback (`afterCompletion`). El objeto anterior se borra
  únicamente tras un commit exitoso (`afterCommit`).
- Al eliminar avatar o portada, o al eliminar la cuenta (`deleteAccount`), los
  borrados en el storage se ejecutan recién post-commit fuera del lock y de la
  transacción de base de datos.
- Si un borrado posterior al commit falla, se registra una advertencia `WARN` saneada
  con plantilla, logger y tipo de excepción y no se propaga el error (la transacción ya terminó).
  El ciclo de vida opera por borrado explícito sin reglas de lifecycle ni versionado
  en S3; los objetos huérfanos eventuales constituyen un riesgo aceptado.

Códigos de error en `GET /media/{key}`:
- Clave inexistente o inválida (no acorde a `{uuid}.(jpg|png)`): `404` sin cuerpo, con cualquier `Accept`.
- Almacenamiento no disponible: `503` sin cuerpo, con cualquier `Accept`.

`PUT /users/me/avatar` y `PUT /users/me/header` responden `503` con `{"error": "Almacenamiento de imágenes no disponible"}` si el storage no está disponible o hay colisión de clave; reintentar genera una clave nueva.

Una imagen inexistente responde 404 (antes 400), también con storage local.

Las URLs de avatar y portada se emiten bajo el prefijo `MEDIA_PUBLIC_PREFIX` (por
defecto `/media`): `{prefijo}/{clave}`, y `{prefijo}/default-avatar.svg` cuando no
existe avatar. Detrás del API Gateway se configura `/api/identity/media`; el Gateway
quita ese prefijo y el servicio sigue sirviendo los archivos en `/media/...`. El
valor debe empezar con `/` o con `http(s)://`; si no, el servicio no arranca. El
contrato completo está en `docs/specs/191-url-publica-de-media.md` de `udesa-x`.

Para composición entre servicios, `GET /internal/users/{id}/profile` requiere
`X-Internal-Api-Key` y devuelve únicamente la proyección pública: id, username,
display name, bio, avatar, portada, fecha de registro y privacidad. Nunca incluye
email, credenciales ni estado administrativo. Una cuenta inexistente, suspendida
o eliminada responde `404`. Mobile no consume esta ruta directamente;
`post-service` la usa al construir `GET /profiles/{id}`.

El flujo `POST /auth/forgot-password` acepta `identifier` (email o username con o sin `@`, sin distinguir mayúsculas) y mantiene
compatibilidad con el campo JSON `email`. El mail es multipart (HTML con un botón y
texto plano) y el link es `{APP_BASE_URL}/auth/reset-password?token=…`, la misma URL
pública https que usa el link de verificación (`app.verification.base-url`; en el
entorno, la clave `app-base-url` del ConfigMap,
`https://tds-group-2.tds-linar.udesa.edu.ar/api/identity`). Abre la página web de
reseteo descrita en "Restablecer contraseña desde el navegador", que funciona en
cualquier cliente de mail y sin build nativa (#234). La antigua variable
`PASSWORD_RESET_URL` (deep link `udesaxmobile://auth/reset-password`) ya no se usa:
la clave `password-reset-url` del ConfigMap y su variable en `k8s/deployment.yaml`
quedan sin efecto y se pueden borrar en una limpieza de K8s aparte.

### Bloqueo administrativo (#54/#162)

Rutas bajo `/admin/users`, con Bearer de una cuenta `MODERATOR` o `SUPERADMIN`. El rol
se lee de la base en cada request, no del JWT: sin token devuelve `401` y con rol
`USER` devuelve `403`. El bloqueo se guarda como el estado `SUSPENDED`. No tiene
relación con el bloqueo entre usuarios de social-service.

- `GET /admin/users/lookup?q=`: búsqueda exacta por ID, email o handle (con o sin
  `@`, sin distinguir mayúsculas). Incluye cuentas suspendidas, para poder
  reactivarlas. Una cuenta inexistente o eliminada devuelve `404`, y `q` vacío
  devuelve `400`.
- `POST /admin/users/{id}/suspend` con `{ "reason": "..." }`: el motivo es
  obligatorio (no puede estar en blanco) y admite hasta 500 caracteres; si no se
  cumple, devuelve `400`. Se guardan el motivo, el autor (`suspendedBy`) y la
  fecha (`suspendedAt`). La suspensión revoca todas las sesiones y los refresh
  tokens, así que el access token vigente del usuario deja de validar en el
  request siguiente, tanto en Identity como en `session-state` para el Gateway.
  Suspender una cuenta ya suspendida devuelve `409` y conserva el motivo original.
- `POST /admin/users/{id}/reactivate`: vuelve la cuenta a `ACTIVE`. Conserva el
  motivo, el autor y la fecha de la última suspensión, que una nueva suspensión
  reemplaza. El historial completo queda en los logs de auditoría (#55). Las sesiones
  revocadas no reviven: el usuario tiene que volver a iniciar sesión. Reactivar una
  cuenta que no está suspendida devuelve `409`.

Las tres rutas devuelven `{ id, username, email, displayName, role, status,
suspensionReason, suspendedAt, suspendedBy }`.

### Buscador y detalle de usuarios (#53/#160)

Mismos roles que el bloqueo (`MODERATOR` o `SUPERADMIN`), releídos de la base en
cada request. Spec:
[udesa-x/docs/specs/53-buscador-de-usuarios.md](https://github.com/tds-gx-2s2026/udesa-x/blob/main/docs/specs/53-buscador-de-usuarios.md).

- `GET /admin/users?q=&page=0`: coincidencia parcial y sin mayúsculas sobre email
  o handle, con los comodines de `LIKE` escapados. Incluye todos los roles y
  estados menos `DELETED`. Sin `q` lista todo. Si `q` es un UUID, busca esa
  cuenta por id exacto. Páginas numeradas de 20, con lo registrado más
  recientemente primero. Devuelve `{ items: [{ id, username, email,
  displayName, role, status, createdAt, lastLoginAt }], page, size, totalElements,
  totalPages }`. `lastLoginAt` es la última conexión (ver "Última conexión") en
  ISO-8601, o `null` si la cuenta no inició sesión desde que se empezó a registrar.
  Un `page` negativo o de 500 en adelante, no numérico, o un `q` de más de 320
  caracteres, devuelve `400`.
- `GET /admin/users/{id}`: los campos del bloqueo más `createdAt`, `lastLoginAt`,
  `followersCount` y `postsCount`. Los contadores los aporta social-service
  (`GET /internal/users/{id}/follow-counts`, follows aceptados) y post-service
  (`GET /internal/users/{id}/posts-count`, originales y respuestas sin borrar),
  con `X-Internal-Api-Key`, en paralelo. Si uno de los dos no responde, el
  detalle llega igual y ese contador viene en `null`. Una cuenta inexistente o eliminada devuelve
  `404`.

#### Última conexión (#172)

`users.last_login_at` (V17, nullable, sin backfill) guarda el último inicio de
sesión exitoso: lo escriben `POST /auth/login`, `POST /auth/admin/login` y el
cambio de la contraseña temporal (#50), que también abre una sesión. No la tocan
los intentos fallidos, las cuentas que reciben `403` (suspendida, en revisión, sin
verificar, contraseña temporal pendiente o rol sin acceso al Backoffice) ni
`POST /auth/refresh`, que rota tokens de una sesión ya abierta. Las cuentas que
no volvieron a entrar desde este cambio la tienen en `null`.

### Creación de administradores (#50)

Contrato completo y decisiones en
[`docs/specs/50-creacion-de-administradores.md`](docs/specs/50-creacion-de-administradores.md).
Las rutas `/admin/admins/**` son exclusivas de `SUPERADMIN` (rol y estado leídos de la
base); un `MODERATOR` recibe `403`.

- `POST /admin/admins` con `{ email, username, displayName, role }` (`MODERATOR` o
  `SUPERADMIN`): crea la cuenta y devuelve **una sola vez** una contraseña temporal
  generada, que vence a las 24 h (`Cache-Control: no-store`). Un email o handle en uso
  devuelve `409`; nunca se promueve una cuenta existente.
- `GET /admin/admins`: lista los administradores con `mustChangePassword` y
  `temporaryPasswordExpiresAt`.
- `POST /admin/admins/{id}/temporary-password`: genera una nueva temporal para un admin
  que todavía no la cambió (`409` si ya la cambió).
- Con la temporal pendiente, `POST /auth/admin/login` y `POST /auth/login` no emiten
  tokens: responden `403` con `code` `PASSWORD_CHANGE_REQUIRED` o
  `TEMPORARY_PASSWORD_EXPIRED`.
- `POST /auth/admin/first-password` (anónimo) con `{ identifier, temporaryPassword,
  newPassword, confirmNewPassword }` cambia la temporal y devuelve el mismo par de
  tokens que el login. Comparte el bloqueo del login administrativo.

`ADMIN_ALLOWED_EMAIL_DOMAINS` (por ejemplo `udesa.edu.ar`, separados por coma) restringe
el dominio del email de los nuevos administradores. Vacía, no hay restricción.

#### Primer SUPERADMIN y seed de administradores (#66)

`/admin/admins` exige un `SUPERADMIN`, así que el primero se crea al arrancar el servicio
a partir de cuatro variables:

| Variable | Ejemplo |
|---|---|
| `BOOTSTRAP_SUPERADMIN_EMAIL` | `admin@udesa.edu.ar` |
| `BOOTSTRAP_SUPERADMIN_USERNAME` | `@superadmin` |
| `BOOTSTRAP_SUPERADMIN_DISPLAY_NAME` | `Super Admin` |
| `BOOTSTRAP_SUPERADMIN_PASSWORD` | 8+ caracteres, una mayúscula y un número |

- Sin `BOOTSTRAP_SUPERADMIN_EMAIL` el bootstrap está desactivado.
- Solo crea la cuenta si no hay ningún `SUPERADMIN` no eliminado. Si ya existe uno, no
  hace nada: reiniciar no duplica la cuenta ni pisa una contraseña que el admin cambió.
- Con el email definido y otra variable vacía, o con valores inválidos (formato, dominio
  fuera de `ADMIN_ALLOWED_EMAIL_DOMAINS`, contraseña débil, email o handle ya usados por
  otra cuenta), **el servicio no arranca** y el log registra el tipo de excepción. Nunca promueve una
  cuenta existente (D3 de #50).
- La contraseña es la configurada, no una temporal: una temporal vencida no tendría
  ningún SuperAdmin que la regenere. Se puede cambiar después desde la cuenta.

Los `MODERATOR` (y otros `SUPERADMIN`) se crean desde ese primer SuperAdmin con
`POST /admin/admins`, o desde `/administradores` en el backoffice. Para reproducir el
entorno desde cero:

1. Completar las variables `BOOTSTRAP_SUPERADMIN_*` en `.env` y levantar el servicio.
2. Entrar al backoffice con ese email y contraseña.
3. Crear los moderadores en `/administradores` y pasarles su contraseña temporal.

En el cluster, las cuatro variables salen de los GitHub Secrets homónimos, a través de
`identity-service-secret`. Si los secrets no están cargados, quedan vacías y el bootstrap
no hace nada.

Quién puede actuar sobre quién (una violación devuelve `403`):

| Actor \ Objetivo | `USER` | `MODERATOR` | `SUPERADMIN` | Propia cuenta |
|---|---|---|---|---|
| `MODERATOR` | ✅ | ❌ | ❌ | ❌ |
| `SUPERADMIN` | ✅ | ✅ | ❌ (sin decidir, falla cerrado) | ❌ |

#### Exportar usuarios a CSV (#57/#169)

`GET /admin/users/export?q=&status=` es **exclusivo de `SUPERADMIN`**: un `MODERATOR`
recibe `403` (CA.2). Descarga `usuarios.csv` como adjunto, con `Cache-Control: no-store`.

- `q` (opcional): texto parcial, sin distinguir mayúsculas, sobre email o handle. Los
  caracteres `%` y `_` se toman literales. Más de 320 caracteres devuelve `400`.
- `status` (opcional): `ACTIVE`, `SUSPENDED` o `UNDER_REVIEW`. Sin `status` se exportan
  los tres. Las cuentas eliminadas nunca se exportan, porque el usuario pidió borrar su
  información (E.1 H4), y `status=DELETED` devuelve `400`.
- Formato: RFC 4180 en UTF-8 con BOM (para que Excel muestre bien los acentos), fin de
  línea CRLF y columnas `ID`, `Handle`, `Email`, `Estado` y `Fecha de Registro` (CA.1).
  El estado usa los valores de la API y la fecha es ISO-8601 en UTC. Filas en orden de
  registro.
- Seguridad: toda celda va entre comillas, y la que empieza con `=`, `+`, `-`, `@`, tab
  o CR se prefija con `'` (regla OWASP contra inyección de fórmulas). Por eso los
  handles salen como `'@ana`.

### Logs de auditoría (#55)

Contrato completo y decisiones en
[`docs/specs/55-logs-de-auditoria.md`](docs/specs/55-logs-de-auditoria.md).

`GET /admin/audit-logs?page=0` y `/admin/audit-logs/?page=0` son exclusivos de
`SUPERADMIN` activo: Spring Security restringe la ruta y el servicio vuelve a leer
rol y estado del actor en la base.
Sin sesión devuelve `401`; sin permiso, `403`; si falla la lectura de los logs, `503`.

- `page` es opcional (si falta o viene vacío vale 0), empieza en 0 y admite hasta
  `99999`, escrito solo con dígitos `0-9`. Cualquier otro valor (signo, espacios,
  hexadecimal, decimales, letras) o uno mayor devuelve `400`. Cada página tiene hasta
  20 registros, ordenados por `createdAt` descendente y, ante un empate, por `id`
  descendente.
- Devuelve `{ items, page, size, totalElements, totalPages }`. Una página más allá
  de la última tiene `items` vacío y conserva los totales.
- Cada ítem incluye `{ id, createdAt, actorId, actorEmail, action, targetUserId,
  targetUsername, detail }`. `actorEmail` es una copia del email leído de la base
  al actuar. `targetUsername` es el handle actual, resuelto en una consulta por
  página; vale `null` si la cuenta no existe o está eliminada.
  `createdAt` lo genera Postgres con `DEFAULT now()` y viaja en ISO-8601 UTC con `Z`.
- Se registran bloqueo (`BLOQUEO_USUARIO`, con el motivo escapado en UTF-8 en `detail`,
  conservando los acentos),
  reactivación (`DESBLOQUEO_USUARIO`), alta de administrador (`ALTA_ADMINISTRADOR`,
  con el rol en `detail`), regeneración de temporal (`NUEVA_CONTRASENA_TEMPORAL`)
  y exportación (`EXPORTACION_USUARIOS`, sin cuenta afectada). Los demás detalles
  son `null`. Nunca se guardan contraseñas ni tokens.
- La fila se inserta en la misma transacción que la acción. Si falla el registro,
  se revierte la acción y responde `503`; la exportación no entrega el CSV.
  El CSV se genera dentro de esa transacción, antes de registrar; si falla la
  generación, responde un error y no queda log.
  Las acciones rechazadas, las lecturas, los logins y el bootstrap no generan logs.
- El historial vive en `admin_audit_logs` (Flyway V13), sin claves foráneas a
  `users`. La entidad es inmutable y el repositorio solo inserta y lee. No hay
  rutas de escritura; Postgres rechaza `UPDATE`, `DELETE` y `TRUNCATE` con triggers.

### Filtrado de bloqueados en búsqueda

`GET /users/search` excluye a los usuarios bloqueados en cualquiera de las dos
direcciones respecto del viewer. Identity pide el set a social-service
(`GET /internal/users/{viewerId}/blocked-ids`, autenticado con
`X-Internal-Api-Key`) y lo aplica dentro del query, antes del `LIMIT`, para que
las páginas sigan devolviendo 20 resultados.

Si social-service no responde (timeout, conexión rechazada o respuesta
inválida), la búsqueda **falla cerrada** con `503`: mostrar un usuario
bloqueado es peor que no responder. Los timeouts del cliente HTTP compartido
se configuran con `HTTP_CLIENT_CONNECT_TIMEOUT_MS` y
`HTTP_CLIENT_READ_TIMEOUT_MS` (por defecto 1000 ms y 2000 ms).

`SOCIAL_SERVICE_URL` indica dónde está social-service (por defecto
`http://localhost:8001`, y `http://host.docker.internal:8001` cuando la
aplicación corre en Compose, igual que `MAIL_HOST`). Como la búsqueda falla
cerrada, apuntar esta variable a un destino inalcanzable hace que todo
`GET /users/search` responda `503`, sin ninguna señal en el arranque. La
llamada además viaja con `INTERNAL_API_KEY`, que debe coincidir con el valor
configurado en social-service.

**Límite conocido:** social corta la respuesta de `blocked-ids` en los 1000
bloqueos más recientes (ordenados por fecha de creación descendente) y marca
`truncated`. Como un set incompleto no garantiza la exclusión, identity
registra un `WARN` y la búsqueda también **falla cerrada** con `503`: un
usuario con más de 1000 bloqueos (en cualquier dirección) no puede buscar
usuarios. Subir el tope es cambiar `MAX_BLOCKED_IDS` en social-service.

## Consulta privada de estado (#192/#202)

`POST /internal/auth/session-state` recibe `{sub, sid}` (UUIDs obligatorios) con `X-Internal-Api-Key`. Gateway debe haber verificado previamente el JWT. Responde 200 `{active:true,sub,sid,role}` con rol actual o 200 `{active:false}` si usuario/sesión no son válidos. Comprueba estado activo, pertenencia y revocación, sin caché, con `Cache-Control: no-store`. Key inválida: 401; payload inválido: 400; persistencia indisponible: 503. Gateway convierte los errores de servicio a 503, sin confundirlos con logout.

Fran aprobó HMAC compartido el 21/09/2026: sólo Gateway recibe JWT_SECRET además de Identity; mantiene tokens actuales. Identity conserva emisión, refresh y revocación. Otros servicios siguen usando `/auth/validate`. Desplegar este endpoint antes de Gateway. Sin migraciones de datos.

## Feedback (#16)

POST /users/me/feedback autenticado recibe content (no vacío, máximo 500), platform (ios/android) y appVersion (1–32 caracteres seguros). El propietario se deriva de la sesión. Responde 201 con id/createdAt tras persistir; 429 al superar dos reportes por usuario en una hora móvil, serializada mediante lock del usuario. Flyway V15 crea feedback_reports e índices y la app recibe privilegios por el callback existente.

Configurar FEEDBACK_SUPPORT_RECIPIENTS como CSV de direcciones de soporte explícitamente autorizadas en GitHub Secrets. Vacío: se acepta y persiste el reporte pero su correo queda pendiente. No se infieren emails de usuarios admin. El scheduler reclama hasta 20 filas con SKIP LOCKED, cada 30 s, y reintenta fallos SMTP entre 30 s y 15 min. MAIL_CONNECTION_TIMEOUT_MS, MAIL_TIMEOUT_MS y MAIL_WRITE_TIMEOUT_MS valen 3000 por defecto. La entrega es al menos una vez; ante caída posterior a aceptación SMTP podría duplicarse, identificable por el ID del asunto. No registrar texto, emails ni cuerpos en telemetría.

Destinatario autorizado por Fran el 16/11/2026 y configurado mediante GitHub Secrets. Falta desplegar y verificar recepción antes de cerrar. [Spec y ADR](https://github.com/tds-gx-2s2026/udesa-x/blob/main/docs/specs/16-feedback.md).

### Bandeja del backoffice (#61)

Exige rol `MODERATOR` o `SUPERADMIN` (Spring Security, `/admin/**`) y además
que el actor siga activo con ese rol en la base; si no, `403`.

| Método | Ruta | Descripción |
|---|---|---|
| GET | `/admin/feedback?status=OPEN&page=0` | Reportes del más nuevo al más viejo, de a 20, `Cache-Control: no-store`. `status`: `OPEN` (default: `NEW` y `READ`, la bandeja principal), `RESOLVED` o `ALL`. `400` con un `status` o `page` inválidos. |
| POST | `/admin/feedback/{id}/read` | `NEW` → `READ`; sigue en la bandeja principal. Idempotente para uno ya leído. `404` si no existe, `409` si ya está resuelto. |
| POST | `/admin/feedback/{id}/resolve` | `NEW`/`READ` → `RESOLVED`; sale de la bandeja principal (si estaba sin leer, también queda leído). `404` si no existe, `409` si ya está resuelto. |

La página es `{"items", "page", "size", "totalElements", "totalPages"}` y cada
item trae `id`, `userId`, `username`, `userStatus`, `content`, `platform`,
`appVersion`, `status`, `createdAt`, `readAt`, `resolvedAt` y `resolvedBy`.
`username` es `null` si la cuenta se eliminó (no se expone el handle de una
cuenta eliminada) y `userStatus` solo si la cuenta ya no existe.

Flyway V16 agrega `status`, `read_at`, `read_by`, `resolved_at` y `resolved_by`
a `feedback_reports`, con checks que impiden que estado y fechas diverjan. Leer
y resolver son `UPDATE` condicionales sobre el estado: dos administradores que
resuelven a la vez no se pisan y el segundo recibe `409`. Los reportes nunca se
borran: `user_id` no tiene foreign key y la baja de cuenta es lógica, así que el
reporte se conserva aunque el autor se bloquee o se elimine (CA.3 de #61).
