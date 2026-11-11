# Spec #288 — Logs saneados en stdout y OTLP

Corrección acordada de la review P1 del PR #73 de Identity, según el
[ADR 0009](https://github.com/tds-gx-2s2026/udesa-x/blob/main/docs/adr/0009-observabilidad-en-grafana-cloud.md).

- El registro de finalización HTTP conserva su contrato actual, idéntico en stdout y OTLP.
- Los demás logs de aplicación y framework emiten un único registro saneado, idéntico en ambos
  destinos: `timestamp`, `level`, `service`, `msg`, `logger` y `trace_id`/`span_id` si hay span activo.
  `msg` usa la plantilla sin interpolar de la aplicación o `Framework log` para terceros y mensajes
  nulos. El origen distingue los mensajes de Spring Boot que usan el logger de la aplicación.
  Se aplica también con OpenTelemetry deshabilitado.
- Si hay excepción, `error_type` contiene hasta cinco clases, de afuera hacia la causa raíz,
  separadas por ` > `. `error_code` contiene el primer SQLState válido de la cadena real de causas
  (`SQLException`, incluida `PSQLException`), si existe. No se agregan otros campos.
- Nunca se registran argumentos, MDC arbitrario, mensajes ni stacks de excepciones, bodies,
  headers, query, emails, tokens o contraseñas.
- Se mantiene la exclusión actual de los logs internos de OpenTelemetry y su transporte para
  evitar que vuelvan al exporter.

Evidencia automatizada: `ContractLogAppenderTest` comprueba igualdad entre destinos, ausencia de
centinelas, allowlist de campos, correlación, causas y SQLState; `HttpTelemetryTest` conserva el
contrato de finalización. `DatabasePermissionsIntegrationTest` ejecuta el migrador contra PostgreSQL
real con credenciales incorrectas: salida distinta de cero, `PSQLException` y `28P01`, sin contraseña.

Validación: `./mvnw -B -ntp spotless:check checkstyle:check` y `./mvnw -B -ntp verify` con Java 17,
PostgreSQL real y credenciales separadas de aplicación y Flyway.
