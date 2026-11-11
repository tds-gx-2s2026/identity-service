# Storage S3 de foto de perfil y portada

Estado: aceptada
Issue: [tds-gx-2s2026/udesa-x#222](https://github.com/tds-gx-2s2026/udesa-x/issues/222)
Padre: [tds-gx-2s2026/udesa-x#204](https://github.com/tds-gx-2s2026/udesa-x/issues/204)
Contrato de URL: `udesa-x/docs/specs/191-url-publica-de-media.md` (#191)
Historias relacionadas: #13 (CA.4, CA.6, CA.7), #9 (eliminación de cuenta)

Ubicación: no había `docs/specs/` en este repo; se crea siguiendo la convención de post-service
(`docs/specs/<issue>-<tema>.md`).

## Problema y resultado esperado

`identity-service` guarda avatar y portada en el filesystem del pod (`LocalImageStorage`,
`app.media.root`). En Kubernetes ese disco es efímero.

Resultado esperado:
- Con `MEDIA_STORAGE=s3` las imágenes se escriben, leen y borran en S3 detrás de `ImageStorage`, con credenciales de la cadena por defecto del SDK (IRSA en EKS). Sin configuración el storage sigue siendo local.
- Los borrados de objetos pasan a ejecutarse recién después del commit, y un objeto recién subido se borra si la transacción revierte.
- "Imagen inexistente" responde 404 y "storage no disponible" responde 503.

## Decisiones aceptadas

| # | Decisión | Descartado |
|---|---|---|
| D1 | `software.amazon.awssdk:bom:2.55.2` importado en `dependencyManagement`, más `software.amazon.awssdk:s3` y `software.amazon.awssdk:sts` (sin `sts`, IRSA falla en la primera llamada). Excluir `software.amazon.awssdk:netty-nio-client` de ambos. Cliente HTTP: `apache5-client`, el default del SDK. | Spring Cloud AWS (compatibilidad con Boot 4.1 sin verificar); `url-connection-client` |
| D3 | Lectura por proxy: `GET /media/{key}` sigue sirviendo los bytes vía `GetObject`. El contrato #191 no cambia; bucket privado; sin `Cache-Control` nuevo. | URL absoluta a S3 o CloudFront; presigned |
| D4 | Un bucket configurable; prefijo del servicio configurable con default `identity/`. Key S3 = `prefijo + key`. En la base se siguen guardando `avatarKey` y `headerKey` sin cambios. El adaptador S3 valida la key con `{uuid}.(jpg\|png)`. | Bucket por servicio |
| D5 | `app.media.storage=${MEDIA_STORAGE:local}`, con valores `local` o `s3`. Validación al arrancar con un mensaje que nombra la variable. Endpoint y path-style opcionales. Nunca access keys. | — |
| D6 | `PutObject` con `If-None-Match: *`. 412, o 409 `ConditionalRequestConflict` → `ImageKeyCollisionException`. | Sobrescritura silenciosa |
| D7 | Not-found (`NoSuchKeyException` o key inválida) → `ImageNotFoundException` → **404**. Errores del SDK → `ImageStorageUnavailableException` → **503**. La policy de infraestructura incluye `s3:ListBucket` con condición de prefijo. | Mapear 403 a not-found |
| D8 | Borrar el objeto anterior sólo después del commit y borrar el objeto nuevo ante rollback, en `updateAvatar`, `updateHeader`, `deleteAvatar`, `deleteHeader` y `deleteAccount`. Las llamadas de borrado a S3 salen de la transacción y del lock. | Mantener el borrado antes del commit |
| D10 | Lifecycle por borrado explícito. Sin versionado ni reglas de lifecycle. | — |
| D11 | Tests unitarios con `S3Client` mockeado (Mockito). Sin emulador ni Testcontainers. | MinIO, LocalStack, Adobe S3Mock |
| D12 | Un ServiceAccount y un IAM Role compartidos por identity-service y post-service: `tds-group-2-s3-sa` (en `udesa-x/k8s/service-account.yaml`) con el role `tds-group-2-s3-role`. Cada servicio sigue usando su propio prefijo (`identity/`). Decidido el 02/10. La policy del role (`tds-group-2-s3-assets-policy`) da `PutObject`, `GetObject`, `DeleteObject` y `ListBucket` sobre todo el bucket `tds-group-2-assets`, que es exclusivo de esta media; verificado en IAM el 02/10. Costo aceptado: con las credenciales de un servicio se puede leer y escribir el prefijo del otro. | Uno por servicio: exige dos roles en IAM con el boundary del grupo y que un docente aplique dos ServiceAccounts, sin otro beneficio que aislar dos prefijos del mismo bucket |

## Requisitos

### R1. Configuración

`src/main/resources/application.properties`:

```properties
# Storage de media (spec 222): local | s3
app.media.storage=${MEDIA_STORAGE:local}
app.media.s3.bucket=${MEDIA_S3_BUCKET:}
app.media.s3.prefix=${MEDIA_S3_PREFIX:identity/}
app.media.s3.region=${AWS_REGION:}
app.media.s3.endpoint=${MEDIA_S3_ENDPOINT:}
app.media.s3.path-style=${MEDIA_S3_FORCE_PATH_STYLE:false}
```

`app.media.root` y `app.media.public-prefix` no cambian.

Reglas (después de `strip()`). Cualquier violación lanza `IllegalArgumentException` con un mensaje que empieza con el nombre de la variable de entorno, y el contexto no arranca:

| Variable | Regla |
|---|---|
| `MEDIA_STORAGE` | `local` o `s3` |
| `MEDIA_S3_BUCKET` | obligatoria con `s3` |
| `MEDIA_S3_PREFIX` | no vacía, no empieza con `/`, sin segmento `..`; si no termina en `/` se le agrega |
| `AWS_REGION` | obligatoria con `s3` |
| `MEDIA_S3_ENDPOINT` | opcional; si está, URI `http` o `https` válida |
| `MEDIA_S3_FORCE_PATH_STYLE` | `true` o `false` |

Con `local`, las variables S3 se ignoran.

### R2. Contrato de `ImageStorage`

La interfaz cambia para que S3 reciba el largo conocido del multipart. El tamaño lo conoce `MultipartFile.getSize()`.

```java
public interface ImageStorage {
    String store(InputStream stream, long contentLength, long maxBytes, String extension) throws IOException;
    Resource load(String key);   // ImageNotFoundException si no existe o la key es inválida
    void delete(String key);     // null → no-op
}
```

### R3. Adaptador S3 (`S3ImageStorage`)

`store(stream, contentLength, maxBytes, extension)`
- Si `contentLength > maxBytes` → `InvalidImageException("La imagen supera el tamaño permitido")`, sin llamar a S3.
- `key = ImageKeys.newKey(extension)`.
- `putObject` con `bucket`, `key(prefijo + key)`, `contentType` según la extensión, `contentLength(contentLength)`, `ifNoneMatch("*")` y `RequestBody.fromInputStream(stream, contentLength)`.
- Devuelve `key` sin prefijo.

`load(key)`
- Si `!ImageKeys.isValid(key)` → `ImageNotFoundException`, sin llamar a S3.
- `getObject` con la key prefijada; devuelve `new InputStreamResource(responseInputStream)`. Tiene que ser exactamente `InputStreamResource`: Spring no consume el stream para calcular el largo sólo con esa clase exacta.

`delete(key)`
- `null` → no-op.
- Key inválida → `InvalidImageException("Ruta de imagen inválida")`, igual que el adaptador local.
- Si no, `deleteObject` con la key prefijada.

Traducción de errores:

| Caso | Excepción |
|---|---|
| `NoSuchKeyException` en `load` | `ImageNotFoundException("Imagen no encontrada")` |
| `S3Exception` con status 412, o 409 con `errorCode` `ConditionalRequestConflict`, en `store` | `ImageKeyCollisionException` |
| Cualquier otra `SdkException` (incluye 403) | `ImageStorageUnavailableException("Almacenamiento de imágenes no disponible", cause)` |

Si `store` falla por cualquier causa que no sea una colisión, antes de lanzar la excepción intenta
un `DeleteObject` de la misma key: un timeout puede llegar después de que S3 guardó el objeto, y
como la key no se devuelve nadie más podría borrarlo. Si ese borrado falla, se registra con `WARN`
y se propaga la falla original. En una colisión no se borra: el objeto existente no es de esta subida.

`S3ImageStorage` implementa `AutoCloseable`; `close()` cierra el `S3Client`.

### R4. Adaptador local

- Implementa la firma nueva de `store` e ignora `contentLength`; el límite lo sigue aplicando `SizeLimitedInputStream`.
- `load` lanza `ImageNotFoundException` si la key no cumple el patrón o el archivo no existe.
- El resto no cambia; en particular, sigue borrando el archivo parcial ante falla.

### R5. Limpieza transaccional (D8)

Componente `ImageCleanup` (sobre `ImageStorage`):
- `deleteAfterCommit(String key)`: `null` → no-op. Con sincronización de transacción activa, registra el borrado para `afterCommit`; sin transacción activa, borra en el momento.
- `deleteOnRollback(String key)`: `null` → no-op. Con sincronización activa, borra en `afterCompletion(STATUS_ROLLED_BACK)`; sin transacción activa no hace nada.
- Toda falla del borrado se registra con `WARN` saneado (plantilla, logger y tipo de excepción)
  según el [spec #288](288-logs-saneados.md) y **no** se propaga: la transacción ya terminó.

Uso:

| Método | Antes | Después |
|---|---|---|
| `ProfileImageService.update` (avatar/portada) | `store` → `save` → `storage.delete(previous)` | `store` → `imageCleanup.deleteOnRollback(newKey)` inmediatamente → `save` → `imageCleanup.deleteAfterCommit(previous)` |
| `ProfileImageService.deleteAvatar` / `deleteHeader` | `storage.delete(key)` antes de `save` | `imageCleanup.deleteAfterCommit(key)` |
| `UserService.deleteAccount` | `imageStorage.delete(avatar)` y `(header)` dentro de la transacción con lock | `imageCleanup.deleteAfterCommit(avatar)` y `(header)` |

Consecuencias:
- Si falla `save` o el commit, la foto anterior queda intacta y el objeto nuevo se borra.
- Si el borrado posterior al commit falla, el objeto queda huérfano y la falla queda registrada en
  el log saneado. Es un riesgo aceptado, documentado en el README.

### R6. Errores HTTP

`GlobalExceptionHandler` agrega, antes del handler genérico de `RuntimeException`:
- `ImageNotFoundException` → 404 `{"error":"Imagen no encontrada"}`.
- `ImageStorageUnavailableException` e `ImageKeyCollisionException` → 503 `{"error":"Almacenamiento de imágenes no disponible"}`. Ante una colisión, reintentar genera una key nueva.

`GET /media/{key}` no usa esos cuerpos: `MediaController` declara `@ExceptionHandler` locales que responden 404 y 503 sin cuerpo, porque un cuerpo JSON con `Accept: image/*` terminaba en 401. Las subidas (`PUT /users/me/avatar|header`) sí responden 503 con el JSON.

Cambio de comportamiento aceptado: una imagen inexistente pasa de 400 a 404, también con storage local.

### R7. Streaming (CA.7 de #13)

La subida sigue leyendo el `MultipartFile` por streams y envía a S3 un `RequestBody.fromInputStream` con largo conocido, sin armar un `byte[]` con la imagen completa.

## Fuera de alcance

- `k8s/` (identity-service#39), bucket, IAM y ServiceAccount.
- `kubectl rollout restart` y verificación de IRSA en el pod: quedan pendientes explícitos de #204.
- Migrar los archivos existentes de los pods.
- `Cache-Control`, CDN, URLs firmadas, cambios del contrato #191, emulador S3.
- Evitar la sobrescritura en el adaptador local (sigue con `REPLACE_EXISTING`).

## Guía de implementación

### `pom.xml`

Agregar, antes de `<dependencies>`:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>software.amazon.awssdk</groupId>
            <artifactId>bom</artifactId>
            <version>2.55.2</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

En `<dependencies>`:

```xml
<dependency>
    <groupId>software.amazon.awssdk</groupId>
    <artifactId>s3</artifactId>
    <exclusions>
        <exclusion>
            <groupId>software.amazon.awssdk</groupId>
            <artifactId>netty-nio-client</artifactId>
        </exclusion>
    </exclusions>
</dependency>
<!-- IRSA: WebIdentityTokenFileCredentialsProvider necesita sts en el classpath -->
<dependency>
    <groupId>software.amazon.awssdk</groupId>
    <artifactId>sts</artifactId>
    <exclusions>
        <exclusion>
            <groupId>software.amazon.awssdk</groupId>
            <artifactId>netty-nio-client</artifactId>
        </exclusion>
    </exclusions>
</dependency>
```

La configuración de JaCoCo no cambia. `S3ImageStorage`, `ImageCleanup` e `ImageStorageConfig` se cubren con tests unitarios y **no** se agregan a las exclusiones.

**Verificación de conflictos con Boot 4.1** (obligatoria antes de cerrar):

```bash
./mvnw -B -ntp dependency:tree -Dincludes=software.amazon.awssdk,org.apache.httpcomponents.client5,org.apache.httpcomponents.core5,io.netty
./mvnw -B -ntp dependency:tree -Dverbose -Dincludes=software.amazon.awssdk,org.apache.httpcomponents.client5,org.apache.httpcomponents.core5,io.netty
```

Se espera:
1. ningún artefacto `io.netty` bajo `software.amazon.awssdk`;
2. `apache5-client` presente;
3. ningún artefacto que el SDK trae de forma transitiva marcado `version managed from X`, con una versión administrada menor que la que declara el SDK.

Si (3) ocurre, fijar en `dependencyManagement`, **antes** del BOM de AWS, la versión que declara el SDK para ese artefacto, con un comentario que cite esta verificación. Pegar el output en la descripción del PR.

### Archivos

| Archivo | Cambio |
|---|---|
| `service/ImageKeys.java` (nuevo) | `final class`; `static boolean isValid(String key)` con `^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.(jpg\|png)$`; `static String newKey(String extension)` (sólo `jpg` o `png`, si no `IllegalArgumentException`); `static String contentType(String key)` |
| `service/ImageStorage.java` | firma de R2 |
| `service/LocalImageStorage.java` | quitar `@Service` (lo crea la config); firma nueva; `load` según R4; `newKey` desde `ImageKeys` |
| `service/S3ImageStorage.java` (nuevo) | `public class S3ImageStorage implements ImageStorage, AutoCloseable`; constructor `(S3Client client, String bucket, String prefix)` |
| `service/ImageCleanup.java` (nuevo) | `@Component`; constructor `(ImageStorage storage)`; métodos de R5; usa `TransactionSynchronizationManager.isSynchronizationActive()` y `registerSynchronization(...)` |
| `config/ImageStorageConfig.java` (nuevo) | `@Configuration`; `@Bean ImageStorage imageStorage(...)` que recibe por `@Value` `app.media.storage`, `app.media.root`, `app.media.s3.bucket`, `.prefix`, `.region`, `.endpoint` y `.path-style`, valida según R1 y devuelve `LocalImageStorage` o `S3ImageStorage`. Para S3: `S3Client.builder().region(Region.of(region))`, más `.endpointOverride(URI)` si hay endpoint y `.forcePathStyle(pathStyle)`, sin `credentialsProvider` explícito. Validación en `static` package-private `S3Settings s3Settings(...)` (record) para testearla. Spring infiere `close()` como método de destrucción. |
| `exception/ImageNotFoundException.java` (nuevo) | `extends RuntimeException` |
| `exception/ImageStorageUnavailableException.java` (nuevo) | `extends RuntimeException`; constructor `(String message, Throwable cause)` |
| `exception/ImageKeyCollisionException.java` (nuevo) | `extends RuntimeException` |
| `controller/GlobalExceptionHandler.java` | handlers de R6 |
| `service/ProfileImageService.java` | inyecta `ImageCleanup`; `storage.store(storageStream, file.getSize(), max, extension)`; limpieza según R5 |
| `service/UserService.java` | reemplaza el campo `ImageStorage imageStorage` por `ImageCleanup imageCleanup`; `deleteAccount` según R5 |
| `README.md` | sección de media (líneas ~436-445): variables de R1, lifecycle, 404/503 |
| `.env.sample` | variables de R1 comentadas, `MEDIA_STORAGE=local`; sin credenciales |

`MediaController`: agrega handlers locales 404/503 sin cuerpo.

## Tests

Unitarios (Surefire, sin `@Tag("integration")`), JUnit 5, Mockito y AssertJ, como la suite actual.

`service/S3ImageStorageTest` (`S3Client` mock)
- `subeConKeyPrefijadaLargoContentTypeEIfNoneMatch`: captura `PutObjectRequest` y afirma bucket, `identity/<uuid>.png`, `contentLength`, `image/png` e `ifNoneMatch("*")`; la key devuelta no lleva prefijo y cumple `ImageKeys.isValid`.
- `rechazaSinLlamarAS3SiElLargoSuperaElMaximo`.
- `traduce412AColision` y `traduce409ConditionalRequestConflictAColision`.
- `traduceOtrosErroresDelSdkAStorageNoDisponible` (en `store`, `load` y `delete`).
- `storeBorraLaKeyIntentadaSiFallaLaSubida` (timeout y error de red): el `DeleteObject` usa la misma key prefijada del `PutObject`. En las colisiones (412/409) no se borra nada.
- `siTambienFallaElBorradoSePropagaLaFallaDeLaSubida`: la causa sigue siendo la falla del `PutObject`.
- `cargaComoInputStreamResourceExacto`: `resource.getClass() == InputStreamResource.class` y los bytes coinciden.
- `traduceNoSuchKeyAImagenNoEncontrada`.
- `keyInvalidaEnLoadEsImagenNoEncontradaSinLlamarAS3`.
- `borraConKeyPrefijada`; `deleteConNullNoLlamaAS3`; `deleteConKeyInvalidaRechaza`.
- `closeCierraElCliente`.

`service/ImageCleanupTest`
- Inicializa la sincronización con `TransactionSynchronizationManager.initSynchronization()` y la limpia con `clearSynchronization()` en `@AfterEach`. Simula el ciclo invocando las sincronizaciones registradas.
- `borraDespuesDelCommitYNoAntes`.
- `noBorraDespuesDeCommitSiHayRollback`.
- `borraElNuevoSoloAnteRollback`.
- `sinTransaccionActivaDeleteAfterCommitBorraEnElMomento`.
- `sinTransaccionActivaDeleteOnRollbackNoBorra`.
- `keyNullEsNoOp`.
- `fallaDelStorageSeRegistraYNoSePropaga`.

`config/ImageStorageConfigTest`
- `porDefectoUsaStorageLocal`.
- `conS3CompletoCreaS3ImageStorage` (sin llamadas de red).
- `normalizaPrefijoConBarraFinal`.
- Parametrizado `fallaNombrandoLaVariable`: `MEDIA_STORAGE=gcs`, bucket vacío, región vacía, prefijo `/identity/`, prefijo `a/../b`, endpoint `ftp://x`, path-style `si`.

`service/ProfileImageServiceTest` (actualizar)
- El constructor recibe `ImageCleanup` mock.
- `aceptaPngPorFirmaYReemplazaAvatarAnterior` verifica `store(any, eq(size), eq(5 MiB), eq("png"))`, `deleteOnRollback(newKey)` y `deleteAfterCommit("old.png")`, y que `storage.delete` no se llama directamente.
- `eliminarAvatarVuelveAlDefault` verifica `deleteAfterCommit("old.jpg")`.
- Nuevo `eliminarPortadaProgramaBorradoPostCommit`.
- Nuevo `siFallaSaveElNuevoQuedaProgramadoParaRollbackYElAnteriorNoSeBorra`.

`service/UserAccountServiceTest` (actualizar)
- Constructor con `ImageCleanup` mock.
- El test de `deleteAccount` verifica `deleteAfterCommit` dos veces en lugar de `imageStorage.delete(null)`.

`service/LocalImageStorageTest` (nuevo)
- `loadDeKeyInexistenteLanzaImagenNoEncontrada`.
- `loadDeKeyInvalidaLanzaImagenNoEncontrada`.
- `storeYLoadConFirmaNueva`.
- La clase sigue excluida del gate, así que este test no busca cobertura sino fijar el cambio a 404.

`controller` (slice o HTTP, con el estilo de los `*HttpTest` existentes)
- `GET /media/{key}` responde 404 con `ImageNotFoundException` y 503 con `ImageStorageUnavailableException`, sin cuerpo, con cualquier `Accept`, incluido `image/*`.

Los tests de integración existentes que usan `@MockitoBean ImageStorage` siguen funcionando: el bean reemplazado es el que produce `ImageStorageConfig`.

## Criterios de aceptación

| ID | Criterio |
|---|---|
| AC.1 | Sin `MEDIA_STORAGE`, el storage es local y las respuestas de subida y borrado no cambian; la única diferencia observable es 404 en lugar de 400 para una imagen inexistente. |
| AC.2 | Con `MEDIA_STORAGE=s3`, subir, leer y borrar usan `PutObject` (con `If-None-Match: *` y largo conocido), `GetObject` y `DeleteObject` sobre `prefijo + key`; la base guarda la misma key que hoy. |
| AC.3 | Reemplazar o eliminar foto de perfil o portada, y eliminar la cuenta, borran el objeto anterior sólo después del commit; si la transacción revierte, la foto anterior queda y el objeto nuevo se borra. |
| AC.4 | Una key inexistente o inválida en `GET /media/{key}` responde 404; S3 no disponible responde 503. |
| AC.5 | Una configuración inválida impide arrancar con un mensaje que nombra la variable. |
| AC.6 | `sts` está en el classpath y ninguna access key aparece en código, properties, README ni `.env.sample`. |
| AC.7 | `./mvnw test` pasa con el gate de JaCoCo (≥ 0.85) y `dependency:tree` no muestra `netty` ni conflictos sin resolver. |
| AC.8 | README documenta variables, lifecycle, limpieza y códigos de error. |

## Validación

Desde `.worktrees/identity-222`:

```bash
./mvnw -B -ntp test
./mvnw -B -ntp dependency:tree -Dincludes=software.amazon.awssdk,org.apache.httpcomponents.client5,org.apache.httpcomponents.core5,io.netty
./mvnw -B -ntp dependency:tree -Dverbose -Dincludes=software.amazon.awssdk,org.apache.httpcomponents.client5,org.apache.httpcomponents.core5,io.netty
```

La integración (`docker compose run --rm integration-tests`) necesita Docker y Postgres. Si se corre en paralelo con otro worktree de identity, sobreescribir `DB_PORT` y `APP_PORT` (Compose publica `5432` y `8080` por defecto). Si Docker no está disponible, queda pendiente para CI y se informa explícitamente.

## Pendiente de infraestructura (#204, fuera de esta rama)

**ConfigMap `identity-service-config`**

| Clave | Env var | Valor |
|---|---|---|
| `media-storage` | `MEDIA_STORAGE` | `s3` |
| `s3-bucket-name` | `MEDIA_S3_BUCKET` | `tds-group-2-assets` (el mismo que post) |
| `media-s3-prefix` | `MEDIA_S3_PREFIX` | `identity/` |
| `s3-region` | `AWS_REGION` | `us-east-2` |

`media-root` deja de usarse con `s3`.

**IAM Policy del role compartido** (D12, `tds-group-2-s3-assets-policy`)
- `s3:PutObject`, `s3:GetObject`, `s3:DeleteObject` sobre `arn:aws:s3:::tds-group-2-assets/*`. El bucket solo guarda la media de identity (`identity/`) y de post (`posts/`).
- `s3:ListBucket` sobre `arn:aws:s3:::tds-group-2-assets`, para que una key inexistente devuelva 404 y no 403.

**IAM Role**
- `tds-group-2-s3-role`, compartido con post-service (D12). Trust en el OIDC de EKS con `sub = system:serviceaccount:tds-group-2:tds-group-2-s3-sa` y `aud = sts.amazonaws.com`.

**Kubernetes**
- ServiceAccount `tds-group-2-s3-sa` en `udesa-x/k8s/service-account.yaml`, con `eks.amazonaws.com/role-arn` del role. Lo aplica un docente, igual que el namespace y el Ingress.
- `serviceAccountName: tds-group-2-s3-sa` sólo en los Deployments de identity-service y post-service.

**Bucket**
- Block Public Access activado; sin versionado.

**Verificación en el cluster**
- En el pod existen `AWS_ROLE_ARN` y `AWS_WEB_IDENTITY_TOKEN_FILE`, y ningún Secret tiene access keys.
- Una foto de perfil responde 200 después de que se recrea el pod: `kubectl rollout restart deployment/identity-service` o un deploy de otro SHA (con `Recreate`, el pod anterior se borra y se crea uno nuevo).

## Impacto en documentación

- `README.md` (sección de media) y `.env.sample`.
- Este spec es la fuente de verdad de la implementación y del review.
