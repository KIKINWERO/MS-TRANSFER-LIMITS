# Evidencia de validación

Fecha: 30/12/2026. Entorno de validación: OpenJDK 27.0.1.1, Maven 3.9.12
(vía Maven Wrapper), Spring Boot 4.2.1 y PostgreSQL 18.7 temporal.

## Puerta automatizada

Comando: `bash scripts/quality-gate.sh`.

| Control | Resultado observado |
|---|---|
| Compilación y empaquetado JAR | BUILD SUCCESS |
| Pruebas unitarias Java | 21 ejecutadas, 0 fallos, 0 errores |
| Pruebas unitarias del harness Python | 10 ejecutadas, OK |
| JaCoCo cobertura de líneas | 98.63% (144/146), mínimo exigido 90% |
| JaCoCo cobertura de ramas | 100% (12/12) |
| Google Java Format (Spotless) | 11 archivos Java conformes |
| Validación estructural OpenAPI 3.0.3 | OK |
| JSON de settings y YAML de configuración/Compose | OK |
| Git pre-push nativo a remoto temporal sin revisión | Bloqueado; remoto vacío |

La cobertura se mide sobre el proyecto completo; no se excluyen clases de producción.
El gate se ejecuta también desde GitHub Actions. No se incluyeron pruebas de integración
ni escaneo de dependencias según lo solicitado.

## Comprobación manual del JAR con PostgreSQL real

Se inició el JAR con un servidor PostgreSQL temporal, sin incluir scripts de integración en el repositorio.
Se ejecutaron solicitudes HTTP con cuentas ficticias. Se observó:

| Solicitud | Resultado observado |
|---|---|
| GET /actuator/health | 200 UP, base de datos activa |
| GET de cuenta sin política | 404 LIMIT_NOT_CONFIGURED |
| PUT WEB límite diario 1,000 / por operación 700 | 200 |
| Dos POST simultáneos de 600, misma cuenta/canal | Un 200 y un 422 DAILY_LIMIT_EXCEEDED |
| GET posterior | Consumo 600, restante 400 |
| POST de 700.01 | 422 OPERATION_LIMIT_EXCEEDED |
| POST de monto negativo o canal inválido | 400 INVALID_REQUEST |
| PUT diario 500 con consumo previo 600 | 409 LIMIT_BELOW_CONSUMPTION |
| Alta y consumo de 600 en BRANCH | 200, independiente de WEB |
| GET no soportado en ruta de PUT | 405 con Problem Details |
| GET /openapi.yaml | 200, contrato disponible |
| Exportación OpenTelemetry | Receptor HTTP temporal recibió POST /v1/traces con protobuf no vacío |

Las respuestas de rechazo comprobadas incluyen type, title, status, detail, instance y code
con application/problem+json. La comprobación concurrente observó consumo final correcto;
la garantía de diseño viene del bloqueo de fila en PostgreSQL y la transacción compartida.

## Límites de esta validación

- Docker Engine no estaba instalado en el entorno de implementación. Se validó la estructura
  de Compose y se confirmó que las etiquetas de imágenes existen, pero no se ejecutó
  `docker compose up --build` ni la interfaz de Jaeger. El JAR y la exportación OTLP sí se probaron.
- El harness está configurado para Claude Code. Se probaron sus scripts con eventos simulados
  únicamente dentro de pruebas unitarias y repositorios temporales. Falta invocar el subagente
  real en una sesión Claude Code autenticada, sobre el commit final, antes de publicar.
- No se ha publicado en GitHub desde este entorno, que carece de una sesión autenticada.
  Sigue el flujo de publicación del README. No se distribuye un recibo de revisión inventado.

## Comprobación adicional en macOS ARM64 (30–31/12/2026)

En el equipo de Enrique se construyó la imagen y se iniciaron los tres servicios con
Docker Compose. PostgreSQL quedó healthy; el microservicio devolvió HTTP 200 UP.
Se verificaron PUT, GET y POST del canal WEB, un rechazo 422 con Problem Details y
dos POST simultáneos de 600 sobre un límite diario de 1,000 (un HTTP 200 y un HTTP 422,
consumo final 600 y restante 400). Jaeger mostró las trazas HTTP.
La puerta local reportó 21 pruebas Java, 10 pruebas Python, BUILD SUCCESS y 98.63%
de cobertura antes de actualizar los hooks.

Claude Code 2.1.352 (Sonnet 5.5) revisó el primer commit local
`ef3fc51601a790ba712f58249197c1744285e6c9` y comunicó PASS, con cinco observaciones LOW.
No se generó el recibo automático en esa sesión. Se amplió el manejo de eventos para
capturar el dictamen de SubagentHandback sin aprobar hasta SubagentStop, y se cubrió
también la variante abreviada del bypass observado. La aprobación de aquel commit
no se reutiliza para la versión corregida: se requiere un nuevo dictamen real y el
recibo correspondiente al nuevo HEAD. La publicación permanece pendiente hasta entonces.
