# Spec #217 — Propagación del cambio de privacidad a Social

- Issue: `tds-gx-2s2026/udesa-x#217` (Sprint 7).
- Relacionado: `tds-gx-2s2026/identity-service#37` (mismo defecto; su parte de timeouts ya está en `main`).
- Patrón de referencia: `udesa-x/docs/specs/9-eliminacion-de-cuenta.md` (D1, D2 y D3, y la §4.1).

## 1. Problema

`PATCH /users/me/privacy` termina en `UserService.updatePrivacy`, que es `@Transactional`. Ese método
guarda `is_private` y, cuando la cuenta pasa de privada a pública, llama de forma sincrónica a
`POST {SOCIAL}/internal/users/{id}/accept-pending-follows` dentro de la misma transacción. Si Social
falla, devuelve 5xx o supera el timeout, la excepción revierte el cambio de privacidad y el
catch-all de `GlobalExceptionHandler` la responde como `400`. Además, la conexión a la base queda
tomada durante la llamada remota, y no existe ningún reintento.

Resultado buscado: el cambio de privacidad se confirma siempre en Identity. La aceptación de las
solicitudes pendientes en Social queda registrada como pendiente y el sistema la completa solo,
sin aceptar solicitudes que no corresponden.

## 2. Decisiones aceptadas

| # | Decisión | Descartado |
|---|---|---|
| D1 | Ante una falla de Social, `PATCH /users/me/privacy` responde `200` con el perfil persistido (`isPrivate=false`). El contrato público no cambia. | 202 o un campo nuevo; 5xx con el cambio ya persistido |
| D2 | Un orquestador no transaccional, en un bean aparte, llama primero al método transaccional y, cuando este retorna, a la propagación. El controller llama al orquestador (mismo patrón que `AccountDeletionService`). | `TransactionSynchronization.afterCommit`; última línea dentro del método transaccional |
| D3 | Lo pendiente se persiste en la columna `users.pending_follows_sync_requested_at` (migración V9). Se setea en la misma transacción que `is_private=false` y se limpia en una transacción propia cuando Social responde 2xx. | tabla outbox genérica; reintento en memoria |
| D4 | Hay un scheduler hermano nuevo, con `app.privacy.reconcile-enabled` y `app.privacy.reconcile-interval-ms` (60000 por defecto). | generalizar el scheduler de bajas |
| D5 | Invariantes contra reintentos viejos (§3.2). La carrera residual se acepta y se documenta (§6). | bloquear la fila durante la llamada remota |
| D6 | #217 es dueño del arreglo. identity#37 queda como "Relacionado" y no se cierra desde este PR. | rebasear sobre #42 |
| D7 | Validación automatizada obligatoria (integración con Postgres real, más timeout real con el `HttpServer` del JDK). El E2E con Social real queda como verificación manual pendiente (§8.3). | sólo E2E manual |
| D8 | No se crea un ADR: este spec más una sección en el README. | ADR |

## 3. Requisitos

### 3.1 Comportamiento observable

- R1. `PATCH /users/me/privacy` con `{"isPrivate": false}` sobre una cuenta privada responde `200`
  con `isPrivate=false`, y ese valor queda persistido **con Social arriba, caído, devolviendo 5xx
  o superando el timeout**. Ninguna excepción del cliente HTTP llega al controller.
- R2. Con `{"isPrivate": true}` no hay ninguna llamada a Social.
- R3. Mientras Social no confirme con un 2xx, `pending_follows_sync_requested_at` queda con valor
  y cada falla registra un `WARN` saneado con plantilla, logger y tipo de excepción según el
  [spec #288](288-logs-saneados.md). Eso es lo que hace observable la reconciliación.
- R4. Un barrido periódico reintenta la aceptación de todas las cuentas pendientes hasta que
  Social responda 2xx. No hay límite de intentos (mismo criterio que #9).
- R5. Reintentar nunca acepta solicitudes creadas mientras la cuenta volvía a ser privada: se
  aplican las invariantes de §3.2.
- R6. Reenviar `PATCH {"isPrivate": false}` sobre una cuenta que ya es pública y tiene la marca
  puesta reintenta la aceptación en ese mismo momento. La respuesta sigue siendo `200`.

### 3.2 Invariantes

- I1. `pending_follows_sync_requested_at` se setea en la misma transacción que la transición de
  `is_private` de `true` a `false`.
- I2. Pasar a `is_private=true` pone `pending_follows_sync_requested_at = NULL` en la misma
  transacción.
- I3. Antes de cada llamada a Social, sea desde el request o desde el barrido, se relee el usuario
  de la base. Sólo se llama si `status=ACTIVE`, `is_private=false` y la marca no es NULL.
- I4. La marca se limpia **sólo** con una respuesta 2xx de Social, en una transacción propia, y de
  forma condicional: únicamente si su valor sigue siendo el que se leyó antes de llamar. Así, una
  transición nueva que ocurra en el medio no se pierde.
- I5. El barrido selecciona sólo `status='ACTIVE' AND is_private=false AND
  pending_follows_sync_requested_at IS NOT NULL`.
- I6. Los timeouts del cliente HTTP (`RestClientConfig`, 1000/2000 ms) acotan cada llamada.
  Ninguna llamada a Social ocurre con una transacción de base abierta.

### 3.3 Alcance

Dentro: identity-service (servicio, controller, migración V9, repositorio, scheduler, tests,
`pom.xml`, `docker-compose.yml`, `application.properties`, `.env.sample`, README).

Fuera:
- cambios en social-service (su endpoint ya es idempotente: si no hay pendientes responde
  `{"accepted": 0}`);
- la divergencia inversa (Social commiteó pero Identity perdió la respuesta): ahora queda
  cubierta sólo porque el reintento es idempotente;
- backfill: con #42 (ya en `main`), una falla de Social después del commit deja la cuenta
  pública sin marca. Esa versión no llegó a un ambiente desplegado: identity-service todavía no
  tiene deploy desde `main` (#39 y #49 siguen abiertos). Por eso no hay filas que migrar;
- cambios de contrato hacia mobile;
- el filtrado de bloqueados de #198.

## 4. Guía de implementación

Paquete base: `com.udesax.identity_service`. La guía nombra clases y firmas para no dejar
decisiones abiertas. Si se desvía, debe preservar los requisitos de §3.

### 4.1 Migración `src/main/resources/db/migration/V9__add_pending_follows_sync.sql`

```sql
-- Marca de aceptación pendiente de follows en social-service tras pasar la cuenta a pública.
-- No NULL = Social todavía no confirmó con 2xx; el barrido de reconciliación la reintenta.
-- Sin backfill: la versión anterior (#42) no llegó a un ambiente desplegado (spec 217, §3.3).
ALTER TABLE users ADD COLUMN pending_follows_sync_requested_at TIMESTAMP WITH TIME ZONE;

-- Índice parcial para el barrido (mismo estilo que idx_users_deletion_reconcile en V7).
CREATE INDEX idx_users_pending_follows_sync
    ON users (id)
    WHERE pending_follows_sync_requested_at IS NOT NULL;
```

### 4.2 Entidad `entity/User.java`

Agregar, junto a los campos de propagación de V7:

```java
@Column(name = "pending_follows_sync_requested_at")
private Instant pendingFollowsSyncRequestedAt;
```

(Lombok genera el getter y el setter.)

Anotar la clase con `@DynamicUpdate` (`org.hibernate.annotations.DynamicUpdate`) para que ninguna escritura con una instantánea vieja reescriba `is_private` ni `pending_follows_sync_requested_at` (ver §6).

### 4.3 Repositorio `repository/UserRepository.java`

```java
@Query("""
        SELECT u.id FROM User u
        WHERE u.status = :status
          AND u.isPrivate = false
          AND u.pendingFollowsSyncRequestedAt IS NOT NULL
        """)
List<UUID> findIdsWithPendingFollowsSync(@Param("status") AccountStatus status);

@Modifying
@Query("""
        UPDATE User u SET u.pendingFollowsSyncRequestedAt = NULL
        WHERE u.id = :id AND u.pendingFollowsSyncRequestedAt = :requestedAt
        """)
int clearPendingFollowsSync(@Param("id") UUID id, @Param("requestedAt") Instant requestedAt);
```

### 4.4 `service/UserService.java`

- `updatePrivacy(UUID userId, UpdatePrivacyRequest request): User` sigue siendo `@Transactional`,
  pero **sólo persiste**:
  - si `nowPrivate` es verdadero: `setPrivate(true)` y `setPendingFollowsSyncRequestedAt(null)` (I2);
  - si `wasPrivate && !nowPrivate`: `setPrivate(false)` y
    `setPendingFollowsSyncRequestedAt(Instant.now().truncatedTo(ChronoUnit.MICROS))` (I1). Se
    trunca a microsegundos, que es la precisión de `timestamptz`;
  - si pasa de pública a pública: no se toca la marca.
- Eliminar `acceptPendingFollows`, y los campos `restTemplate`, `socialServiceBaseUrl` e
  `internalApiKey` con sus imports, porque ya no tienen uso en esta clase.

### 4.5 `service/PrivacyPropagationMarker.java` (nuevo)

```java
@Service
@RequiredArgsConstructor
public class PrivacyPropagationMarker {
    private final UserRepository userRepository;

    /** Limpia la marca sólo si sigue valiendo requestedAt (I4). Devuelve true si limpió. */
    @Transactional
    public boolean clearPendingFollowsSync(UUID userId, Instant requestedAt) { ... }
}
```

Es un bean separado para que el proxy aplique `@Transactional`, igual que `DeletionPropagationMarker`.

### 4.6 `service/PrivacyPropagationService.java` (nuevo)

```java
@Service
@RequiredArgsConstructor
public class PrivacyPropagationService {
    private final RestTemplate restTemplate;
    private final UserRepository userRepository;
    private final PrivacyPropagationMarker propagationMarker;
    @Value("${app.social-service.base-url}") private String socialServiceBaseUrl;
    @Value("${internal.api-key}") private String internalApiKey;

    /** No lanza excepciones. Relee, llama a Social y limpia la marca sólo con 2xx. */
    public void acceptPendingFollows(UUID userId) { ... }
}
```

Algoritmo de `acceptPendingFollows`:
1. `userRepository.findById(userId)`. Si no existe, o `status != ACTIVE`, o `isPrivate()`, o la
   marca es `null`, retorna sin llamar (I3).
2. Guarda `requestedAt = user.getPendingFollowsSyncRequestedAt()`.
3. `POST {socialServiceBaseUrl}/internal/users/{userId}/accept-pending-follows` con el header
   `X-Internal-Api-Key`, vía `restTemplate.postForEntity(url, new HttpEntity<>(headers), Void.class)`.
4. Si `response.getStatusCode().is2xxSuccessful()`, llama a
   `propagationMarker.clearPendingFollowsSync(userId, requestedAt)`.
5. Cualquier `Exception` o respuesta que no sea 2xx: `logger.warn("Failed to accept pending
   follows in social service for user {}", userId, e)` (o el status). No se relanza.

### 4.7 `service/PrivacyChangeService.java` (nuevo orquestador, no transaccional)

```java
@Service
@RequiredArgsConstructor
public class PrivacyChangeService {
    private final UserService userService;
    private final PrivacyPropagationService propagationService;

    public User updatePrivacyWithPropagation(UUID userId, UpdatePrivacyRequest request) {
        User saved = userService.updatePrivacy(userId, request);   // commitea acá
        if (!saved.isPrivate() && saved.getPendingFollowsSyncRequestedAt() != null) {
            propagationService.acceptPendingFollows(userId);         // R1, R6
        }
        return saved;
    }
}
```

La respuesta se construye con `saved`, que es el estado confirmado. El resultado de la
propagación no la modifica.

### 4.8 Reconciliación

- `service/PrivacyReconciliationService.java` (nuevo, inyectable):
  `public void reconcile()` recorre
  `userRepository.findIdsWithPendingFollowsSync(AccountStatus.ACTIVE)` y llama a
  `propagationService.acceptPendingFollows(id)` para cada id. Un fallo no corta el recorrido,
  porque el propagador no lanza excepciones.
- `service/PrivacyReconciliationScheduler.java` (nuevo, wrapper delgado):

```java
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.privacy.reconcile-enabled", havingValue = "true", matchIfMissing = true)
public class PrivacyReconciliationScheduler {
    private final PrivacyReconciliationService reconciliationService;

    @Scheduled(fixedDelayString = "${app.privacy.reconcile-interval-ms:60000}")
    public void reconcilePendingFollowsSync() { reconciliationService.reconcile(); }
}
```

### 4.9 Controller `controller/UserController.java`

- Inyectar `PrivacyChangeService privacyChangeService`.
- `updatePrivacy` devuelve
  `UserProfileResponse.from(privacyChangeService.updatePrivacyWithPropagation(userId(authentication), request))`.
- No cambian la ruta, el request ni la respuesta.

### 4.10 Configuración

- `src/main/resources/application.properties`:
  ```properties
  app.privacy.reconcile-interval-ms=${PRIVACY_RECONCILE_INTERVAL_MS:60000}
  app.privacy.reconcile-enabled=${PRIVACY_RECONCILE_ENABLED:true}
  ```
- `.env.sample`:
  ```properties
  PRIVACY_RECONCILE_INTERVAL_MS=60000
  PRIVACY_RECONCILE_ENABLED=true
  ```
- `pom.xml`: agregar `<app.privacy.reconcile-enabled>false</app.privacy.reconcile-enabled>` en
  los `systemPropertyVariables` de Surefire **y** de Failsafe, junto al de bajas.
- `docker-compose.yml`, servicio `identity-service`:
  `PRIVACY_RECONCILE_INTERVAL_MS: ${PRIVACY_RECONCILE_INTERVAL_MS:-60000}` y
  `PRIVACY_RECONCILE_ENABLED: ${PRIVACY_RECONCILE_ENABLED:-true}`.
- `FlywayMigrationIntegrationTest`: agregar `"--app.privacy.reconcile-enabled=false"` en los
  arranques parciales, junto a `--app.deletion.reconcile-enabled=false`.

## 5. Coordinación

- **identity-service#42** ya está en `main` con dos commits sobre `updatePrivacy`:
  - `c2c00cc` llama a Social en `TransactionSynchronization.afterCommit`.
  - `f198c0a` repite esa llamada en cada `PATCH {"isPrivate": false}`, aunque la cuenta ya sea
    pública, para que el cliente pueda reintentar.

  Ese enfoque contradice D2: una falla después del commit no deja rastro y sólo se recupera si el
  cliente reintenta.
- Al mergear `main` en esta rama se conserva el diseño de este spec. `UserService` no hace
  llamadas HTTP y se quitan los tests de #42
  (`alPasarDePrivadaAPublica_seAceptanLosFollowsDespuesDelCommit` y
  `alReintentarPonerPublicaUnaCuentaYaPublica_seVuelvenAAceptarLosFollows`).
- El caso de `f198c0a` queda cubierto sin depender del cliente:
  - mientras Social no confirme, la marca sigue puesta y el barrido reintenta (R4);
  - un `PATCH` público repetido con la marca puesta reintenta en el momento (R6, `U-CS1`);
  - con la marca limpia, Social ya confirmó y no se vuelve a llamar.
- #48 (bloqueo administrativo) tomó `V8`, así que la migración de este spec es `V9`.
- identity#37 se referencia como "Relacionado" en el PR; no se cierra desde aquí.

## 6. Riesgos

- **Carrera residual (aceptada, D5).** Puede ocurrir esta secuencia: el barrido o el request
  relee "pública con marca", el usuario pasa a privada, un tercero envía una solicitud (nace
  PENDING porque Social consulta la privacidad en vivo) y recién ahí llega el
  `accept-pending-follows`. Esa solicitud queda aceptada. La ventana está acotada por la duración
  de una llamada (como máximo ~3 s con los timeouts actuales). Cerrarla exigiría bloquear la
  fila durante la llamada remota, que es justamente lo que este arreglo elimina.
- **Escrituras concurrentes con una instantánea vieja del usuario.** Sin `@DynamicUpdate`, Hibernate reescribía todas las columnas de `users`. Una escritura concurrente sobre otro campo (por ejemplo, subir el avatar) que había leído el usuario antes de un `PATCH {"isPrivate":true}` volvía a dejar `is_private=false` y la marca vieja al commitear, y el barrido aceptaba solicitudes con la cuenta privada. `User` usa `@DynamicUpdate`, así que cada `UPDATE` escribe sólo las columnas modificadas. Un `PATCH` de pública a pública ya no reescribe la marca. Regresión cubierta por `PrivacyConcurrentWriteIntegrationTest`.
- **Social caído por mucho tiempo:** hay un `WARN` por cuenta pendiente en cada ciclo (igual que
  en #9).
- **Rollback:** los cambios son aditivos. Revertir el código deja la columna V9 inerte (no se
  edita ni se borra la migración aplicada).

## 7. Criterios de aceptación

| # | Criterio | Evidencia |
|---|---|---|
| CA1 | Falla parcial documentada; la respuesta HTTP coincide con el estado persistido (R1) | este spec y el README; `IT1`, `IT2` |
| CA2 | La llamada remota no revierte el cambio confirmado (R1, I6) | `U-CS2`, `IT2`, `T1` |
| CA3 | Retry y reconciliación observables e idempotentes (R3 a R6, I1 a I5) | `U-PS*`, `U-RS*`, `IT3` a `IT6` |
| CA4 | Tests de éxito, timeout, 5xx y reintento sin aceptar dos veces | `U-PS1` a `U-PS5`, `T1`, `IT3`, `IT4` |
| CA5 | Flujo integrado con Social arriba y caído | `IT1` a `IT4` (automatizado) y §8.3 (manual, pendiente) |

## 8. Validación

### 8.1 Tests nuevos o modificados

Unitarios (Mockito, sin base de datos). Los nombres siguen el estilo en español de
`UserServiceTest`.

`UserServiceTest` (reemplazar los dos tests de privacidad actuales):
- `U-US1 alPasarDePrivadaAPublica_marcaAceptacionPendienteYNoLlamaASocial`: `isPrivate=false`, la
  marca queda con valor y `restTemplate` nunca se invoca (el mock deja de existir en la clase).
- `U-US2 alPasarAPrivada_limpiaLaMarcaPendiente`: se parte de una cuenta pública con marca y queda
  `isPrivate=true` con la marca en `null`.
- `U-US3 alPasarDePublicaAPublica_conservaLaMarca`: la marca previa no cambia.

`PrivacyChangeServiceTest` (nuevo):
- `U-CS1 conMarcaPendienteDisparaLaPropagacionDespuesDePersistir`: `InOrder` verifica
  `updatePrivacy` y después `acceptPendingFollows`.
- `U-CS2 devuelveElUsuarioPersistidoAunqueLaPropagacionNoConfirme`: devuelve el mismo `User`, con
  `isPrivate=false`.
- `U-CS3 alPasarAPrivadaNoPropaga`: `acceptPendingFollows` no se invoca.

`PrivacyPropagationServiceTest` (nuevo):
- `U-PS1 exito2xxLimpiaLaMarcaConElValorLeido`: URL, header `X-Internal-Api-Key` y
  `clearPendingFollowsSync(userId, requestedAt)`.
- `U-PS2 error5xxNoLimpiaYNoLanza`: `HttpServerErrorException` no se propaga y no hay llamada
  al marker.
- `U-PS3 timeoutNoLimpiaYNoLanza`: `ResourceAccessException` produce el mismo resultado.
- `U-PS4 cuentaPrivadaSinMarcaOInactivaNoLlamaASocial`: tres casos parametrizados, cero llamadas
  HTTP.
- `U-PS5 usuarioInexistenteNoLlamaASocial`.

`PrivacyReconciliationServiceTest` (nuevo):
- `U-RS1 reintentaCadaIdPendiente`: un `acceptPendingFollows` por cada id devuelto.
- `U-RS2 sinPendientesNoPropaga`.

`PrivacyReconciliationSchedulerTest` (nuevo):
- `U-SC1 delegaEnElServicioDeReconciliacion`.

`UserControllerDeletionTest`: agregar el mock de `PrivacyChangeService`. Si se prefiere, crear
`UserControllerPrivacyTest` con `U-CT1 updatePrivacyDelegaEnElOrquestador`.

`PrivacyPropagationHttpTimeoutTest` (nuevo, sin Spring, como `DeletionPropagationHttpTimeoutTest`):
- `T1 readTimeoutAcotaUnSocialColgadoYNoLimpiaLaMarca`: `HttpServer` del JDK que no responde,
  `new RestClientConfig().restTemplate(500L, 500L)`. Afirma `assertTimeout(3 s)`, que el
  servidor recibió el request, que no hubo excepción y que el marker no fue invocado. El
  `UserRepository` se mockea y devuelve una cuenta pública con marca.

Integración (`@Tag("integration")`, `@SpringBootTest`, `@AutoConfigureMockMvc`, Postgres real,
`@MockitoBean RestTemplate`, `app.privacy.reconcile-enabled=false` y
`app.deletion.reconcile-enabled=false` en `@DynamicPropertySource`, autenticación vía
`AuthService.login` y `Bearer`), en `PrivacyPropagationIntegrationTest` (nuevo):
- `IT1 socialArribaRespondePublicoYLimpiaLaMarca`: `PATCH /users/me/privacy {"isPrivate":false}`
  responde `200` con `isPrivate=false`. En la base: `is_private=false` y la marca `NULL`. Una
  llamada a Social.
- `IT2 socialCaidoRespondePublicoYDejaLaMarca`: el mock lanza `ResourceAccessException`. Responde
  `200` con `isPrivate=false`. En la base: `is_private=false` y la marca no `NULL`.
- `IT3 reconciliacionConSocialRecuperadoLimpiaLaMarca`: partiendo del estado de IT2 (preparado en el propio test), el mock responde 200 y se
  llama a `PrivacyReconciliationService.reconcile()`. La marca queda `NULL` y hubo una llamada
  nueva.
- `IT4 reintentoNoVuelveALlamarUnaVezConfirmado`: partiendo del estado de IT3, un segundo `reconcile()` no hace
  ninguna llamada adicional a Social.
- `IT5 volverAPrivadaLimpiaLaMarcaYElBarridoNoLlama`: Social caído, pasa a pública (marca con
  valor), después a privada (marca `NULL`). `reconcile()` no llama a Social.
- `IT6 barridoSeleccionaSoloActivasPublicasConMarca`: en `findIdsWithPendingFollowsSync(ACTIVE)`
  aparece sólo la cuenta ACTIVE, pública y con marca. Quedan fuera una privada con marca forzada,
  una SUSPENDED con marca y una pública sin marca.
- `IT7 limpiezaCondicionalNoBorraUnaMarcaNueva`: `clearPendingFollowsSync(id, valorViejo)`
  devuelve `false` y conserva la marca actual.
- `PrivacyConcurrentWriteIntegrationTest.escrituraConcurrenteDeAvatarNoResucitaLaPrivacidadNiLaMarca`: una subida de avatar concurrente con un `PATCH {"isPrivate":true}` no revierte `is_private` ni la marca, y el barrido no llama a Social.
- `PrivacyPropagationIntegrationTest.patchNoMantieneTransaccionNiConexionDuranteLaLlamadaASocial`
- `PrivacyPropagationIntegrationTest.reconciliacionNoMantieneTransaccionNiConexionDuranteLaLlamadaASocial`
- `PrivacyPropagationIntegrationTest.socialConRespuestaNo2xxSinExcepcionNoLimpiaLaMarca`
- `PrivacyReconciliationSchedulerWiringTest`
- `PrivacyPropagationMarkerTest`

`FlywayMigrationIntegrationTest`:
- `appliedMigrations` pasa de `8` a `9` (`V8` es la suspensión administrativa de #162).
- Agregar la verificación de que existen la columna `pending_follows_sync_requested_at`
  (nullable) y el índice `idx_users_pending_follows_sync`.

### 8.2 Comandos

```bash
# Unitarios + gate de cobertura (85%), sin Docker
./mvnw test

# Suite completa (unit + integración + gate) contra Postgres real en contenedor.
# DB_PORT evita chocar con el Postgres de otro worktree; dentro de la red se usa 5432.
DB_PORT=55217 docker compose run --rm tests
```

Se espera `BUILD SUCCESS` en ambos, con los tests nuevos listados y el gate de JaCoCo sin
fallar. Nota: compose y Spring cargan el `.env` local si existe, y ese archivo puede
sobrescribir estos valores.

### 8.3 Verificación manual E2E (pendiente, no automatizada)

Requiere identity y social levantados con la misma `INTERNAL_API_KEY`, y Social alcanzable en
`SOCIAL_SERVICE_URL`. Usar `PRIVACY_RECONCILE_INTERVAL_MS=10000` para no esperar un minuto.

1. Crear las cuentas A (privada) y B. B envía una solicitud de follow a A: queda `PENDING` en Social.
2. Con Social **arriba**: A hace `PATCH /users/me/privacy {"isPrivate":false}`. Se espera `200`,
   `isPrivate=false`, la solicitud de B `ACCEPTED` y
   `SELECT pending_follows_sync_requested_at FROM users WHERE id='<A>'` en `NULL`.
3. Volver A a privada. C envía una solicitud (`PENDING`).
4. **Detener** Social. A pasa a pública: se espera `200` con `isPrivate=false`, la marca con valor
   y un `WARN` en los logs de identity.
5. **Levantar** Social. Esperar un ciclo del barrido: la solicitud de C pasa a `ACCEPTED` y la
   marca vuelve a `NULL`.
6. Repetir el paso 4, volver A a privada antes de levantar Social, y después levantarlo.
   Una solicitud creada mientras A es privada debe seguir `PENDING` después de varios ciclos.

Registrar en el PR el resultado de cada paso. Si no se ejecuta en este sprint, declararlo
pendiente de forma explícita, con el mismo criterio que #9.

## 9. Documentación

README, nueva subsección "Cambio de privacidad y propagación" junto a "Eliminación de cuenta y
propagación":
- `200` con el estado persistido;
- la aceptación en Social es posterior y reintentable;
- la columna `pending_follows_sync_requested_at`;
- la carrera residual;
- las variables `PRIVACY_RECONCILE_INTERVAL_MS` y `PRIVACY_RECONCILE_ENABLED` (apagada en tests).
