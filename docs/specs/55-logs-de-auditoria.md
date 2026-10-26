# Spec #55 — Logs de auditoría

- Historia: `tds-gx-2s2026/udesa-x#55` ([E.5 H6]). Sub-issues: back `#168`, front `#167`.
- Repos afectados: `identity-service` (dueño de los datos y del contrato), `udesa-x/api-gateway`,
  `backoffice-web`.
- Depende de: bloqueo administrativo `#54`/`#162`, creación de administradores `#50` y exportación
  `#57`/`#169`, todos en `main`.

## 1. Problema y resultado esperado

Las acciones administrativas no dejan historial. De una suspensión queda solo la última en `users`
(`suspension_reason`, `suspended_at`, `suspended_by`), y la siguiente la pisa. El alta de
administradores, la regeneración de contraseñas temporales y la exportación de usuarios no dejan
ningún registro. La migración `V8` y `AdminUserService.reactivate` ya dejan el historial completo
para esta historia.

Resultado: cada acción administrativa que termina bien deja un registro inmutable con quién la hizo,
qué hizo, sobre qué cuenta y cuándo. Un SuperAdmin lo consulta en la pantalla "Auditoría" del
Backoffice, paginado y con lo más reciente primero.

## 2. Criterios de aceptación

De la historia (#55):

- CA.1: el sistema registra email del admin, acción (ej. `BLOQUEO_USUARIO`), entidad afectada (ID de
  usuario) y timestamp.
- CA.2: los logs son de solo lectura y ningún administrador puede borrarlos.
- CA.3: los registros se muestran paginados y ordenados por fecha descendente.

Reparto: #168 (back) cubre CA.1, CA.2 y la parte back de CA.3 (devolver los logs paginados y en
orden descendente). #167 (front) cubre la parte front de CA.3 (mostrarlos paginados en ese orden)
y la validación de punta a punta de que las acciones generan su log.

## 3. Decisiones aceptadas

| # | Decisión | Descartado |
|---|---|---|
| D1 | Los logs viven en identity-service, en la tabla `admin_audit_logs` de su Postgres. Todas las acciones administrativas actuales están en identity ([ADR 0001](https://github.com/tds-gx-2s2026/udesa-x/blob/main/docs/adr/0001-tres-servicios-por-dominio.md)), así que el log se escribe en la misma base que la acción. | Un servicio de auditoría nuevo; un log por servicio que el Backoffice junte |
| D2 | Se registran las acciones administrativas que cambian una cuenta o sacan datos y que terminan bien: bloqueo, reactivación, alta de administrador, nueva contraseña temporal y exportación CSV (§5). | Registrar lecturas (lookup, buscador, detalle, el propio log), logins, intentos rechazados y el bootstrap del primer SuperAdmin |
| D3 | Cada registro guarda el id y una copia del email del admin tomada de la base al momento de la acción, la acción, el id de la cuenta afectada y un detalle opcional. Al leer, se agrega el handle actual de la cuenta afectada si no está eliminada. | Copiar email o handle de la cuenta afectada: quedarían datos de una cuenta que pidió borrar su información (E.1 H4), igual que en la exportación |
| D4 | El log se escribe en la misma transacción que la acción. Si no se puede registrar, la acción se revierte y responde `503`. Si la acción falla, no queda log. | Registrar después, aparte: una acción podría quedar hecha sin log |
| D5 | No hay rutas de escritura; entidad/repositorio solo insertan y leen; los triggers rechazan `UPDATE`, `DELETE` y `TRUNCATE`. Con [#253](253-credenciales-flyway-y-aplicacion.md), `identity_app` deja de ser dueña de la tabla: el callback revoca esos permisos y solo concede `SELECT`/`INSERT`. Tampoco puede desactivar los triggers. | Solo por convención en el código; `REVOKE` como única defensa (antes de #253 la app era dueña de la tabla y no la frenaba) |
| D6 | Solo `SUPERADMIN` ve los logs. Lo controlan el Gateway, Spring Security y el servicio, que relee rol y estado del actor en la base. | Que también los vea `MODERATOR`: el log sirve para controlar a los administradores, y la gestión de admins y la exportación ya son exclusivas de `SUPERADMIN` |
| D7 | Páginas numeradas de 20, con el total de registros y de páginas, ordenadas por `created_at` descendente con desempate por `id` descendente. Es la misma forma de página que el buscador de #53. | Cursor opaco; tamaño de página elegido por el cliente |
| D8 | Backoffice: pantalla `/auditoria`, solo para `SUPERADMIN`, con una tabla de solo lectura y paginación. | Mostrar el log dentro de otra pantalla |

## 4. Datos

Migración `V13__create_admin_audit_logs.sql` (`V11` es la migración Java `restore_profile_unicode` y `V12` agrega el estado `UNDER_REVIEW`):

| Columna | Tipo | Notas |
|---|---|---|
| `id` | `BIGINT GENERATED ALWAYS AS IDENTITY`, PK | Crece con cada registro; desempata el orden (D7) |
| `created_at` | `TIMESTAMPTZ NOT NULL DEFAULT now()` | Hora de Postgres, generada por la base al insertar; nunca un valor de la JVM ni del cliente |
| `actor_id` | `UUID NOT NULL` | Sin FK, como `suspended_by`: las cuentas se borran con soft-delete y es un puntero de auditoría |
| `actor_email` | `VARCHAR(320) NOT NULL` | Copia del email del actor al momento de la acción (CA.1) |
| `action` | `VARCHAR(64) NOT NULL` | Uno de los códigos de §5 |
| `target_user_id` | `UUID` | Cuenta afectada. Sin FK. `null` solo en la exportación |
| `detail` | `TEXT` | Opcional, según la acción (§5) |

- Índice sobre `(created_at DESC, id DESC)` para el listado.
- Una función de trigger rechaza la operación con un error. Se engancha `BEFORE UPDATE OR DELETE ...
  FOR EACH ROW` y `BEFORE TRUNCATE ... FOR EACH STATEMENT` (D5).
- `DROP TABLE` no dispara esos triggers. Si algún día hay que sacar la tabla, se hace con una
  migración nueva.
- El trigger frena a la app y a los errores, no a quien administra la base. El dueño de la tabla
  puede sacarlo, y un superusuario puede desactivarlo en su sesión
  (`session_replication_role = replica`). Limitar eso es tema de permisos de la base, fuera de esta
  historia.

## 5. Qué se registra

| Acción (`action`) | Dónde | `target_user_id` | `detail` |
|---|---|---|---|
| `BLOQUEO_USUARIO` | `AdminUserService.suspend` (`POST /admin/users/{id}/suspend`) | cuenta suspendida | el motivo, tal como queda en `users.suspension_reason` (escapado) |
| `DESBLOQUEO_USUARIO` | `AdminUserService.reactivate` (`POST /admin/users/{id}/reactivate`) | cuenta reactivada | `null` |
| `ALTA_ADMINISTRADOR` | `AdminAccountService.create` (`POST /admin/admins`) | admin creado | rol asignado: `MODERATOR` o `SUPERADMIN` |
| `NUEVA_CONTRASENA_TEMPORAL` | `AdminAccountService.regenerate` (`POST /admin/admins/{id}/temporary-password`) | admin al que se le regeneró | `null` |
| `EXPORTACION_USUARIOS` | `AdminUserService.export` (`GET /admin/users/export`) | `null` | `null` |

Reglas:

- El actor es el admin autenticado. Su email sale del registro que la acción ya lee de la base para
  validar rol y estado, no del JWT.
- Se registra solo cuando la acción termina bien: un `403`, `404`, `409` o `400` no deja log.
- Nunca se guarda una contraseña, temporal o no, ni ningún token.
- `export` usa una transacción de escritura: lee los usuarios y genera el CSV antes de registrar
  el log, todo dentro del servicio. Si falla la generación, responde un error y no queda log.
  Si el registro falla, responde `503` y no entrega el CSV.
- El registro va en un componente propio (por ejemplo `AdminAuditService`), al que llaman los
  servicios de admin dentro de su transacción. Esos servicios no capturan errores del log ni abren
  una transacción aparte (`REQUIRES_NEW`).
- Una acción administrativa nueva (#56, #59, #39) registra con el mismo componente y agrega su
  código.

## 6. Contrato HTTP (identity-service)

### `GET /admin/audit-logs?page=0`

También responde `GET /admin/audit-logs/?page=0`, con la misma respuesta y permisos.

Exige un actor `SUPERADMIN` y `ACTIVE`, leído de la base. `SecurityConfig` restringe
`/admin/audit-logs` y `/admin/audit-logs/**` a `SUPERADMIN` antes del comodín `/admin/**`.

- `page` es opcional y empieza en 0. Si falta o viene vacío (`page=`), vale 0. Solo se aceptan
  dígitos decimales `0-9`, hasta `99999`. Cualquier otra cosa (signo, espacios, hexadecimal como
  `0x10`, decimales, letras) responde `400`. El tope mantiene el offset (`page × 20`) dentro de un
  `int`, y equivale a dos millones de registros. Una página más allá de la última devuelve `items`
  vacío con los totales.
- Orden: `created_at` descendente, después `id` descendente.

Respuesta `200`:

```json
{
  "items": [
    {
      "id": 42,
      "createdAt": "2026-10-17T18:03:11.482Z",
      "actorId": "8c0e…",
      "actorEmail": "mod@udesa.edu.ar",
      "action": "BLOQUEO_USUARIO",
      "targetUserId": "1f3a…",
      "targetUsername": "@ana",
      "detail": "Spam reiterado"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

- `targetUsername` es el handle actual de `targetUserId`. Vale `null` si no hay cuenta afectada, si
  la cuenta no existe o si está `DELETED`. Se resuelve con una sola consulta por página.
- `detail` viaja como se guardó: el motivo de un bloqueo llega escapado, como `suspensionReason` en
  las respuestas de #162.

Errores:

- `400`: página inválida.
- `401`: sin sesión válida. Como en el resto de las rutas, `JwtAuthenticationFilter` resuelve este
  caso y esta historia no lo cambia: un actor suspendido o eliminado ya no tiene sesión válida, y
  una falla al validar el token deja el request como anónimo.
- `403`: sesión válida con un rol distinto de `SUPERADMIN`, o un actor cuyo rol o estado cambió
  entre la validación y la lectura (el servicio lo relee en la base y falla cerrado).
- `503`: la base no responde al leer los logs.

No hay `POST`, `PUT`, `PATCH` ni `DELETE` sobre `/admin/audit-logs`. Un intento responde un error
y no modifica nada.

## 7. API Gateway

| Método | Ruta pública | Upstream | Acceso |
|---|---|---|---|
| GET | `/api/identity/admin/audit-logs` | `/admin/audit-logs` | `SUPERADMIN` |

Cualquier otro método sobre esa ruta responde `404 Route not exposed by API Gateway`. `USER` y
`MODERATOR` reciben `403` sin llegar a Identity, que igual vuelve a validar al actor.

## 8. Backoffice

- Ruta `/auditoria` detrás de `ProtectedRoute roles={['SUPERADMIN']}`, con el link "Auditoría" en
  la navegación lateral solo para `SUPERADMIN`.
- Tabla de solo lectura, sin acciones sobre los registros. Columnas:
  - **Fecha y hora**: `createdAt` en hora local, formato `es-AR` de 24 h con segundos.
  - **Administrador**: `actorEmail`.
  - **Acción**: etiqueta en castellano. "Bloqueo de usuario", "Reactivación de usuario", "Alta de
    administrador", "Nueva contraseña temporal" y "Exportación de usuarios". Un código desconocido se
    muestra tal cual, así una acción nueva no rompe la pantalla.
  - **Usuario afectado**: `targetUsername` si viene, más `targetUserId`. "—" si no hay cuenta
    afectada.
  - **Detalle**: en `BLOQUEO_USUARIO`, el motivo decodificado como texto (las entidades HTML se
    muestran como caracteres, nunca como HTML). En las demás acciones, `detail` tal cual llega. Sin
    detalle, "—".
  - Una fecha que no se puede interpretar se muestra tal cual llega.
- Paginación con "Anterior" y "Siguiente", y el texto "Página N de M". Se deshabilitan en los
  extremos. Sin registros: "Todavía no hay acciones registradas."
- Errores: `401` "Tu sesión expiró. Volvé a iniciar sesión."; `403` "No tenés permiso para ver el
  registro de auditoría."; configuración del Gateway inválida; cualquier otro error, mensaje
  genérico con un botón "Reintentar" que vuelve a pedir la página que falló. Con un error no
  queda visible la tabla de la página anterior.
- Si `main` ya tiene un `decodeEntities` compartido (#161 lo extrae a `components/accountStatus.ts`),
  se reusa. Si no, va un helper local a la pantalla, para no chocar con ese PR.
- E2E manual `e2e/audit-log.e2e.ts`, en la suite de Playwright existente. Con un `SUPERADMIN`
  (`E2E_ADMIN_*`) bloquea y reactiva por API a la cuenta víctima (`E2E_VICTIM_*`), con un motivo
  único. Después abre `/auditoria` y verifica que las dos filas más recientes son la reactivación
  y el bloqueo de esa cuenta, con el motivo y el email del admin. La cuenta queda activa antes y
  después de correr.

## 9. Fuera de alcance

- Registrar acciones de otros servicios. Si #59 (borrado forzado, en post) u otra historia
  agrega una acción administrativa fuera de identity, esa historia decide cómo llega al log; la
  opción natural es una ruta `/internal` con API key ([ADR 0004](https://github.com/tds-gx-2s2026/udesa-x/blob/main/docs/adr/0004-llamadas-internas-por-http-con-api-key.md)).
- Filtros, búsqueda o exportación del log; retención o purga.
- Registrar los filtros de la exportación, los intentos rechazados, las lecturas o los logins (#58).
- El bootstrap del primer SuperAdmin (#66): no lo hace un admin desde el panel.
- Mostrar el log a `MODERATOR`.

## 10. Riesgos, dependencias y rollback

- **Conflictos de texto con los PRs abiertos de #53** (identity-service#67, udesa-x#247,
  backoffice-web#15). Tocan `AdminUserService` (campos y `export`), `routes.ts`,
  `public-routes.md`, `App.tsx` y `AppShell.tsx`. Los cambios de esta historia en esos archivos se
  limitan a lo indispensable. El conflicto lo resuelve quien mergee segundo.
- **Tests con la tabla inmutable.** Ningún test puede vaciar `admin_audit_logs`. Los de
  integración verifican sus propios registros (por actor o por cuenta afectada) y no totales
  globales.
- **Paginación con registros nuevos.** Con offset y lo más nuevo primero, si entran registros
  mientras alguien pagina, "Siguiente" puede repetir filas. Se acepta, igual que en #53;
  un cursor por `(created_at, id)` lo resolvería.
- **Orden de deploy:** identity, después el Gateway y por último el Backoffice. Si el Gateway
  publica la ruta antes que identity, el upstream responde `401`/`404` y no hay riesgo. Si el
  Backoffice llega antes que el Gateway, la pantalla muestra el error genérico.
- **Rollback:** revertir el código deja la tabla y sus registros, que no molestan. No hay
  datos existentes que migrar.

## 11. Evidencia por criterio

| CA | Evidencia automatizada |
|---|---|
| CA.1 | Unit: cada una de las 5 acciones registra el código, el actor con su email de la base, la cuenta afectada y el detalle de §5; una acción rechazada no registra; si el registro falla, la acción propaga el error. Integración (HTTP + Postgres): suspender, reactivar, crear admin, regenerar la temporal y exportar dejan su fila con `actorEmail`, `action`, `targetUserId` y `createdAt`, y aparecen en `GET /admin/audit-logs`. |
| CA.2 | Integración: `UPDATE`, `DELETE` y `TRUNCATE` sobre `admin_audit_logs` fallan en la base; `POST`/`PUT`/`PATCH`/`DELETE` a `/admin/audit-logs` no modifican nada. Gateway: solo `GET` publicado. Backoffice: la pantalla no ofrece acciones sobre los registros. |
| CA.3 | Integración: orden descendente con desempate, páginas de 20 sin repetir, totales y `page` inválida en `400`. Gateway: ruta, método y rol. Backoffice: "Anterior"/"Siguiente", "Página N de M", deshabilitados en los extremos, en el orden recibido. |
| D6 | Identity: `MODERATOR` y `USER` en `403`. Gateway: `USER` y `MODERATOR` en `403`. Backoffice: link y ruta solo para `SUPERADMIN`. |
| E2E | `e2e/audit-log.e2e.ts` contra el entorno desplegado, después del deploy de los tres repos (manual, como el resto de la suite). |

Gates de cada repo, según sus `AGENTS.md`: identity `./mvnw verify` (unit, integración contra
Postgres y JaCoCo ≥ 85%) y lint; Gateway, lint, typecheck y tests con cobertura; Backoffice
`npm run lint`, `npx tsc -b`, `npm run test:coverage` (≥ 85%) y `npm run build`.

## 12. Documentación

- identity `README.md`: sección "Logs de auditoría (#55)" junto a las otras de administración.
- `udesa-x/api-gateway/docs/public-routes.md` y `session-state-contract.md`: la ruta nueva y su rol.
- `udesa-x/docs/datos.md`: la tabla `admin_audit_logs`.
- backoffice `README.md`: la pantalla, la navegación por rol y el E2E nuevo.
