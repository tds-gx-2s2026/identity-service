# Spec #50 — Creación de administradores

- Historia: `tds-gx-2s2026/udesa-x#50` ([E.5 H1]). Sub-issues: back `#154`, front `#156`.
- Repos afectados: `identity-service` (dueño del contrato), `udesa-x/api-gateway`, `backoffice-web`.
- Depende de: login administrativo `#51` (`POST /auth/admin/login`, ya en `main`).

## 1. Criterios de aceptación

- CA.1: la contraseña del nuevo admin se crea desde el panel y se fuerza su cambio en el primer login.
- CA.2: control de roles (SuperAdmin, Moderador); un Moderador no puede crear admins.
- CA.3: la contraseña temporal vence a las 24 h; si venció, un SuperAdmin genera una nueva.
- CA.4: si hay una restricción institucional definida, el email debe pertenecer a un dominio autorizado.

## 2. Decisiones aceptadas

| # | Decisión | Descartado |
|---|---|---|
| D1 | Un SuperAdmin puede crear cuentas `MODERATOR` y `SUPERADMIN`. Nadie más crea admins. | Solo `MODERATOR` |
| D2 | La contraseña temporal la genera Identity y se devuelve **una sola vez** en la respuesta; el SuperAdmin se la pasa al nuevo admin. No se guarda en claro. | La elige el SuperAdmin; envío por email |
| D3 | Un email o handle ya registrado (de cualquier cuenta, incluidas las de usuarios comunes) se rechaza con `409`. No se promueven cuentas existentes. | Promover al usuario existente |
| D4 | El cambio obligatorio es un paso aparte y anónimo: con contraseña temporal el login **no emite tokens**, responde `403` con `code`, y el cliente llama a `POST /auth/admin/first-password`. Recién ahí se emite la sesión. | Sesión limitada a "solo cambiar contraseña" |
| D5 | Dominios autorizados en `app.admin.allowed-email-domains` (env `ADMIN_ALLOWED_EMAIL_DOMAINS`), separados por coma. Vacío = sin restricción. | Dominio fijo |
| D6 | (#66) El primer `SUPERADMIN` lo crea Identity al arrancar desde `BOOTSTRAP_SUPERADMIN_*`, solo si no existe ninguno no eliminado. Su contraseña es la configurada (no temporal: no habría quién regenerarla) y respeta D3 y D5. Configuración incompleta o inválida = el servicio no arranca. | Migración SQL con credenciales; script manual contra la base; promover un usuario existente |

## 3. Datos

Migración `V10__add_admin_temporary_password.sql`:

- `users.must_change_password BOOLEAN NOT NULL DEFAULT FALSE`
- `users.temporary_password_expires_at TIMESTAMP WITH TIME ZONE` (null si no hay contraseña temporal vigente)

Las cuentas creadas por este flujo quedan `ACTIVE`, `email_verified = true` (las da de alta un
SuperAdmin) y `terms_accepted = false`.

## 4. Contrato HTTP (identity-service)

Todos los endpoints `/admin/admins/**` exigen que el actor sea `SUPERADMIN` y `ACTIVE`, leído de la
base (no del JWT). Un `MODERATOR` recibe `403 {"error": "Solo un SuperAdmin puede gestionar administradores"}`.
Las respuestas que incluyen una contraseña temporal llevan `Cache-Control: no-store`.

### 4.1 `POST /admin/admins` — alta

Request:

```json
{ "email": "ana@udesa.edu.ar", "username": "@ana_mod", "displayName": "Ana", "role": "MODERATOR" }
```

- `email`: formato válido; dominio autorizado si D5 está configurado. Se normaliza a minúsculas.
- `username`: mismo patrón que el registro (`^@[A-Za-z0-9_]{3,14}$`).
- `role`: `MODERATOR` o `SUPERADMIN`.

Respuesta `201`:

```json
{
  "admin": { "id": "…", "email": "…", "username": "…", "displayName": "…", "role": "MODERATOR",
             "status": "ACTIVE", "mustChangePassword": true, "temporaryPasswordExpiresAt": "…" },
  "temporaryPassword": "…",
  "temporaryPasswordExpiresAt": "…"
}
```

Errores: `400` validación / rol inválido / dominio no autorizado (`"El email debe pertenecer a un
dominio autorizado: udesa.edu.ar"`); `403` actor no SuperAdmin; `409` email o handle en uso.

### 4.2 `GET /admin/admins` — listado

Devuelve las cuentas `MODERATOR` y `SUPERADMIN` no eliminadas, ordenadas por email, con el mismo
objeto `admin` de §4.1. Lo usa el panel para mostrar el estado de cada una y regenerar contraseñas.

### 4.3 `POST /admin/admins/{id}/temporary-password` — regenerar (CA.3)

Solo para un admin que todavía no cambió su contraseña (`mustChangePassword = true`), venza o no la
anterior. Genera una nueva, la vuelve a vencer a 24 h, resetea su bloqueo administrativo y responde
`200` con el mismo cuerpo que §4.1. Errores: `404` si el id no es un admin; `409` si ya cambió su
contraseña (resetear la contraseña real de otro admin no es parte de esta historia).

### 4.4 Login con contraseña temporal (D4)

`POST /auth/admin/login` **y** `POST /auth/login`, después de verificar la contraseña (y de los
chequeos de rol y estado existentes), si `mustChangePassword = true`:

- vigente → `403 {"code": "PASSWORD_CHANGE_REQUIRED", "error": "Tenés que cambiar la contraseña temporal antes de ingresar."}`
- vencida → `403 {"code": "TEMPORARY_PASSWORD_EXPIRED", "error": "La contraseña temporal venció. Pedile una nueva a un SuperAdmin."}`

`/auth/login` también lo aplica: si no, un admin pendiente podría obtener tokens con rol
administrativo por el login de la app y saltearse el cambio.

### 4.5 `POST /auth/admin/first-password` — cambio obligatorio (anónimo)

```json
{ "identifier": "ana@udesa.edu.ar", "temporaryPassword": "…", "newPassword": "…", "confirmNewPassword": "…" }
```

Orden de chequeos (mismo bloqueo administrativo que `/auth/admin/login`: 3 intentos, 30 min):

1. bloqueado → `423` con `lockedUntil`;
2. contraseña incorrecta → cuenta el intento, `401` genérico (o `423` si este lo bloquea);
3. rol `USER` → `403` "Acceso restringido a administradores"; suspendida → `403`;
4. `mustChangePassword = false` → `409` "La contraseña ya fue cambiada. Ingresá normalmente.";
5. vencida → `403` `TEMPORARY_PASSWORD_EXPIRED`;
6. `newPassword` no cumple `PasswordPolicy`, no coincide con la confirmación o es igual a la temporal → `400`;
7. éxito: guarda el hash nuevo, limpia `mustChangePassword` y el vencimiento, resetea contadores,
   crea la sesión y responde `200` con el mismo cuerpo que `/auth/admin/login`.

`POST /auth/reset-password` (por email) también limpia `mustChangePassword`: la persona demostró ser
dueña del email y eligió una contraseña propia.

## 5. API Gateway

Rutas nuevas en `PUBLIC_ROUTES`:

| Método | Ruta pública | Upstream | Acceso |
|---|---|---|---|
| POST | `/api/identity/auth/admin/first-password` | `/auth/admin/first-password` | anónima |
| GET, POST | `/api/identity/admin/admins` | `/admin/admins` | `SUPERADMIN` |
| POST | `/api/identity/admin/admins/:uuid/temporary-password` | `/admin/admins/:uuid/temporary-password` | `SUPERADMIN` |

El Gateway filtra por rol como primera barrera; Identity vuelve a validar el actor contra la base.

## 6. Backoffice

- Login: ante `PASSWORD_CHANGE_REQUIRED`, el mismo formulario pasa a pedir la nueva contraseña (y su
  confirmación) y llama a `first-password` con el identificador y la temporal ya ingresados. El
  éxito deja al admin logueado. `TEMPORARY_PASSWORD_EXPIRED` muestra el mensaje del backend.
- `/administradores`, solo `SUPERADMIN` (link desde el dashboard): formulario de alta y listado de
  admins con su estado (activo / pendiente hasta HH:MM / contraseña temporal vencida). La contraseña
  temporal se muestra una sola vez, con botón para copiarla. Los pendientes tienen
  "Generar nueva contraseña".

## 7. Evidencia por criterio

| CA | Evidencia automatizada |
|---|---|
| CA.1 | Servicio: alta guarda hash y `mustChangePassword`. HTTP: login con temporal → 403 `PASSWORD_CHANGE_REQUIRED`; `first-password` → tokens; login posterior con la nueva → 200. Front: flujo de cambio en `LoginPage`. |
| CA.2 | Servicio y HTTP: `MODERATOR` → 403 en los tres endpoints `/admin/admins`. Gateway: ruta con `roles: ['SUPERADMIN']`. Front: el link y la ruta solo para SuperAdmin. |
| CA.3 | Servicio: vencimiento a +24 h; login y `first-password` con temporal vencida → `TEMPORARY_PASSWORD_EXPIRED`; regenerar renueva contraseña y vencimiento. |
| CA.4 | Servicio: dominio fuera de la lista → 400; lista vacía → acepta cualquiera; comparación sin distinguir mayúsculas. |

## 8. Fuera de alcance

- Resetear la contraseña de un admin que ya la cambió, editar o dar de baja admins.
- Envío de la contraseña temporal por email.
- Audit log de quién creó a quién (#55).
