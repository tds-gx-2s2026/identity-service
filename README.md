# Identity Service

Microservicio Spring Boot de identidad y autenticacion, respaldado por PostgreSQL.

Mientras el servicio no este desplegado en AWS, cada integrante del equipo puede
ejecutar la aplicacion y PostgreSQL con Docker Compose siguiendo esta guia. Cuando
exista el entorno en AWS, la aplicacion usara Amazon RDS mediante variables de
entorno y no sera necesario levantar la base local para trabajar contra ese entorno.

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
   `APP_BASE_URL` y `PASSWORD_RESET_URL`. Para desarrollo mobile, esta última
   usa `udesaxmobile://auth/reset-password`, que abre la pantalla de una
   development build. Expo Go no registra el esquema propio y sólo debe usarse
   con una URL `exp://.../--/auth/reset-password` para pruebas puntuales. Dentro de la red de Compose, la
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

```text
GET /internal/users/{id}
```

Devuelve `{ id, isPrivate }` para que otros servicios (por ejemplo
`social-service`) consulten si una cuenta es privada sin exponer el perfil
completo. `isPrivate` es `false` por defecto (las cuentas nacen públicas).
Usuario inexistente responde `400`; usuario suspendido o eliminado responde
`403`, igual que el resto de los endpoints que dependen de `activeUser`.

Esta ruta queda sin autenticación (`permitAll`) por ahora — es una decisión
de seguridad pendiente de discutir en equipo, no una omisión. Ver PR #27
para el contexto completo.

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

## Despliegue en AWS

Usar Amazon RDS for PostgreSQL dentro de subredes privadas. El servicio debe
recibir las siguientes variables desde el entorno (idealmente, la credencial
desde AWS Secrets Manager):

- `DB_HOST`: endpoint de RDS, sin puerto.
- `DB_PORT`: normalmente `5432`.
- `DB_NAME`: nombre de la base.
- `DB_USERNAME` y `DB_PASSWORD`: credenciales de la aplicacion.
- `DB_POOL_SIZE`: maximo de conexiones de esta instancia del servicio.

Tambien se puede definir `DATABASE_URL` con la URL JDBC completa; por ejemplo:

```text
jdbc:postgresql://mi-instancia.xxxxxx.us-east-1.rds.amazonaws.com:5432/identity_db?sslmode=require
```

El security group de RDS debe aceptar el puerto 5432 solamente desde el
security group del servicio (ECS/EKS/EC2), nunca desde todo Internet. En
produccion se recomienda habilitar cifrado, backups automaticos, Multi-AZ segun
la criticidad y proteccion contra borrado.

Cada cambio futuro del esquema debe agregarse como una nueva migracion (`V2__...sql`,
`V3__...sql`, etc.); una migracion ya aplicada no se edita.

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

Cuando `POST /auth/login` rechaza una cuenta pendiente de verificación responde `403`
con `code: "EMAIL_NOT_VERIFIED"`. Los clientes deben decidir el flujo de reenvío por
ese código estable y usar `error` únicamente como texto para mostrar.

Las imágenes se validan por su firma binaria y se transfieren al storage mediante
streams. En desarrollo se guardan bajo `MEDIA_ROOT` (por defecto `./data/media`); en
producción se puede reemplazar `ImageStorage` por un adaptador S3 sin cambiar la API.
Cuando no existe avatar, la respuesta usa `/media/default-avatar.svg`.

El flujo `POST /auth/forgot-password` acepta `identifier` (email o username) y mantiene
compatibilidad con el campo JSON `email`. `PASSWORD_RESET_URL` configura el enlace que
se envía por correo; por defecto usa `udesaxmobile://auth/reset-password`. En
producción debe reemplazarse por un Universal Link/App Link HTTPS del dominio público,
para abrir la app instalada y ofrecer un fallback web cuando no esté disponible.
