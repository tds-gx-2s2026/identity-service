# Identity Service

Microservicio Spring Boot de identidad y autenticacion, respaldado por PostgreSQL.

Mientras el servicio no este desplegado en AWS, cada integrante del equipo debe
ejecutar PostgreSQL localmente con Docker siguiendo esta guia. Cuando exista el
entorno en AWS, la aplicacion usara Amazon RDS mediante variables de entorno y
no sera necesario levantar la base local para trabajar contra ese entorno.

## Como levantar el proyecto localmente

### Requisitos

- Git.
- Java 17 (`java -version` debe mostrar la version 17).
- Docker Desktop abierto y funcionando.

No hace falta instalar Maven ni PostgreSQL: el repositorio incluye Maven Wrapper
y la base se ejecuta en Docker.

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

3. Levantar PostgreSQL:

   ```bash
   docker compose up -d postgres
   ```

4. Comprobar que la base este lista:

   ```bash
   docker compose ps
   ```

   El contenedor `identity-postgres` debe aparecer con estado `healthy`.

5. Levantar la aplicacion:

   ```bash
   ./mvnw spring-boot:run
   ```

   En Windows, usar:

   ```powershell
   .\mvnw.cmd spring-boot:run
   ```

   Cuando el log muestre `Started IdentityServiceApplication`, la API estara
   disponible en `http://localhost:8080`. La terminal debe quedar abierta
   mientras se use la aplicacion; `Ctrl+C` la detiene de forma segura.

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
docker compose up -d postgres
./mvnw spring-boot:run
```

Para detener solamente la aplicacion, presionar `Ctrl+C`. Para detener tambien
PostgreSQL sin borrar sus datos:

```bash
docker compose stop
```

Para ejecutar las pruebas con PostgreSQL levantado:

```bash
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

### Problemas comunes

- `no configuration file provided`: la terminal no esta ubicada dentro de la
  carpeta `identity-service`.
- `./mvnw: no such file or directory`: entrar al repositorio con
  `cd identity-service`. En Windows se usa `.\mvnw.cmd`.
- PostgreSQL no aparece como `healthy`: comprobar que Docker Desktop este
  abierto y revisar `docker compose logs postgres`.
- El puerto `5432` ya esta ocupado: detener el PostgreSQL local u otro
  contenedor que este usando ese puerto.
- El puerto `8080` ya esta ocupado: cerrar la otra instancia de la aplicacion.

### Reiniciar la base local

Si la base local fue creada por una version anterior que usaba
`spring.jpa.hibernate.ddl-auto=update`, Flyway encontrara un esquema con tablas
pero sin el historial de migraciones y la aplicacion no podra arrancar. Para
esta primera adopcion de Flyway no se conservan esas bases locales: hay que
eliminar el volumen y dejar que `V1__create_identity_schema.sql` recree el
esquema.

El siguiente comando elimina todas las cuentas, tokens y demas datos locales, y
recrea la base desde las migraciones:

```bash
docker compose down -v
docker compose up -d --wait postgres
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

Las imágenes se validan por su firma binaria y se transfieren al storage mediante
streams. En desarrollo se guardan bajo `MEDIA_ROOT` (por defecto `./data/media`); en
producción se puede reemplazar `ImageStorage` por un adaptador S3 sin cambiar la API.
Cuando no existe avatar, la respuesta usa `/media/default-avatar.svg`.

El flujo `POST /auth/forgot-password` acepta `identifier` (email o username) y mantiene
compatibilidad con el campo JSON `email`. `PASSWORD_RESET_URL` configura el enlace que
se envía por correo.
