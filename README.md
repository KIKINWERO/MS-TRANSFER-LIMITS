# MS-TRANSFER-LIMITS

Caso práctico — Enrique Jiménez Téllez.

Microservicio REST que administra límites de transferencias por cuenta y canal, y registra el
consumo del día de forma atómica con PostgreSQL. El foco es la consistencia de los datos, la
reproducibilidad y una puerta de calidad obligatoria antes de publicar el código.

## 1. Ejecución rápida

**Opción A — Docker Compose (recomendada).** Solo requiere Docker Engine/Desktop con Compose v2.
Desde la raíz del proyecto:

```bash
docker compose up --build -d
docker compose ps
curl -i http://localhost:8080/actuator/health
```

Si la aplicación aún está arrancando, espera unos segundos y consulta de nuevo. Debe responder
`200` con el campo `"status":"UP"`.

| Recurso | Dirección |
|---|---|
| API | http://localhost:8080 |
| Salud (incluye PostgreSQL) | http://localhost:8080/actuator/health |
| Contrato OpenAPI 3.0.3 | http://localhost:8080/openapi.yaml |
| Trazas Jaeger | http://localhost:16686 |

Para detener sin borrar datos: `docker compose down`.
Para reiniciar la base desde cero, **eliminando todos sus datos**: `docker compose down -v`.

**Opción B — Maven local.** Requiere JDK 27, Git, Python 3 y Docker para DB/Jaeger. No requiere instalar Maven:
el Maven Wrapper fija Maven 3.9.12 y verifica el checksum de su distribución.

```bash
java -version                         # 27.x
docker compose up -d db jaeger
export DB_PASSWORD=limits_dev_only    # solo para el entorno local de demostración
./mvnw -B -ntp clean verify
java -jar target/ms-transfer-limits-1.0.0.jar
```

En Windows, usa Git Bash para los scripts; en PowerShell puedes compilar con
`./mvnw.cmd clean verify` y definir `$env:DB_PASSWORD="limits_dev_only"`.

Variables externas: `DB_URL` (por defecto JDBC localhost:5432/transfer_limits), `DB_USER`
(limits), `DB_PASSWORD` (obligatoria para ejecución directa), `LIMITS_TIME_ZONE`
(America/Mexico_City), `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT`
(http://localhost:4318/v1/traces), `TRACING_SAMPLING` (1.0 para demo).

El usuario y la contraseña de Compose son exclusivamente de desarrollo y los puertos se
publican solo en localhost. Cambia el secreto y la configuración de acceso para otros entornos.

## 2. Contrato y ejemplos

El identificador de la ruta se llama `accountId` (se corrigió el typo `accoundId` del enunciado).
Los canales son `MOBILE` (app móvil), `WEB`, `BRANCH` (sucursal). Los montos se manejan en una
misma unidad monetaria por cuenta, con máximo dos decimales y sin punto flotante.

| Método | Endpoint | Resultado |
|---|---|---|
| GET | /api/v1/accounts/{accountId}/limits | Límites y consumo por canal/día |
| PUT | /api/v1/accounts/{accountId}/limits/{channelId} | Crea o actualiza el límite de un canal |
| POST | /api/v1/accounts/{accountId}/transfer-validations | Valida y consume solo si aprueba |
| GET | /actuator/health | Estado del servicio |

Ejemplo reproducible con una cuenta nueva desde Bash:

```bash
BASE=http://localhost:8080/api/v1/accounts/DEMO-$(date +%s)

# Alta/actualización de los tres canales
for channel in MOBILE WEB BRANCH; do
  curl -sS -X PUT "$BASE/limits/$channel" \
    -H 'Content-Type: application/json' \
    -d '{"dailyLimit":1000.00,"operationLimit":700.00}'
  echo
done

# 200: aprueba 600, consumo 600 y disponible 400
curl -i -X POST "$BASE/transfer-validations" \
  -H 'Content-Type: application/json' -d '{"channel":"WEB","amount":600.00}'

# 422: no consume, quedan 400 disponibles
curl -i -X POST "$BASE/transfer-validations" \
  -H 'Content-Type: application/json' -d '{"channel":"WEB","amount":600.00}'

# 422: excede el límite individual
curl -i -X POST "$BASE/transfer-validations" \
  -H 'Content-Type: application/json' -d '{"channel":"WEB","amount":700.01}'

# 200: consulta consumo de los tres canales
curl -sS "$BASE/limits"
```

Un rechazo de negocio responde con `Content-Type: application/problem+json` y RFC 9457:

```json
{
  "type": "urn:ms-transfer-limits:daily-limit-exceeded",
  "title": "Daily limit exceeded",
  "status": 422,
  "detail": "Amount 600.00 exceeds the remaining daily limit of 400.00.",
  "instance": "/api/v1/accounts/DEMO-123/transfer-validations",
  "code": "DAILY_LIMIT_EXCEEDED"
}
```

Códigos: 400 entrada inválida o límites inconsistentes, 404 cuenta/canal sin configuración,
409 reducción del diario por debajo de lo consumido, 422 transferencia no permitida,
503 indisponibilidad de persistencia y 500 error inesperado, sin exponer detalles internos.
Actuator mantiene su formato nativo de salud.

## 3. Diseño y concurrencia

```text
Cliente HTTP -> LimitsController -> LimitsService (@Transactional)
                                          |
                                          v
                                 LimitRepository (JDBC)
                                          |
                                          v
                        account_limits / daily_consumption (PostgreSQL)

Actuator + Micrometer Tracing + OpenTelemetry -> OTLP HTTP -> Jaeger
```

- `account_limits`: PK (account_id, channel), límites diario e individual.
- `daily_consumption`: PK (account_id, channel, business_date), acumulado del día.
- Una política puede crearse mediante PUT; GET lista canales configurados, sin inventar límites.
- Una fecha de negocio nueva comienza en cero sin un job de reinicialización. El reloj es inyectable.

La operación de validación y consumo se ejecuta en una sola transacción READ COMMITTED:

1. Bloquea la política de esa cuenta/canal con `SELECT ... FOR UPDATE`.
2. Obtiene la fecha de negocio y comprueba el límite por operación.
3. Lee el consumo actual de esa fecha y verifica el disponible.
4. Si aprueba, incrementa el consumo con un UPSERT parametrizado y confirma la transacción.
5. Si rechaza o falla, no incrementa el consumo; la transacción se revierte.

Dos peticiones simultáneas del mismo canal no leen un acumulado obsoleto: la segunda espera el
bloqueo de la primera, y después lee el consumo confirmado. PUT utiliza el mismo bloqueo,
por lo que no hay carreras entre cambio de límite y transferencia. Canales diferentes pueden
trabajar de forma independiente. Se usa un bloqueo de base de datos, no un mutex de la JVM;
por ello el mecanismo también aplica a distintas instancias que comparten PostgreSQL.

**Demostración manual de concurrencia (opcional, no es una prueba de integración del build):**

```bash
BASE=http://localhost:8080/api/v1/accounts/RACE-$(date +%s)
curl -sS -X PUT "$BASE/limits/WEB" -H 'Content-Type: application/json' \
  -d '{"dailyLimit":1000.00,"operationLimit":700.00}'
for i in 1 2; do
  curl -sS -w '\nHTTP %{http_code}\n' -X POST "$BASE/transfer-validations" \
    -H 'Content-Type: application/json' -d '{"channel":"WEB","amount":600.00}' &
done
wait
curl -sS "$BASE/limits"
```

Resultado esperado: un HTTP 200, un HTTP 422, consumo final 600 y disponible 400.

## 4. Observabilidad

Genera una petición GET/PUT/POST y entra a Jaeger (puerto 16686). Busca el servicio
`MS-TRANSFER-LIMITS`. El starter de OpenTelemetry de Spring Boot exporta spans HTTP por OTLP,
con sampling configurable (las variables estándar de OpenTelemetry también pueden modificar el sampler); los logs incluyen correlación trace/span cuando existe contexto.
Solo Actuator health está expuesto. No se agregan identificadores de cuenta, montos o cuerpos
como atributos de trazas ni logs propios.

## 5. Pruebas y calidad

```bash
./mvnw spotless:apply       # Google Java Format
./mvnw -B -ntp clean verify # compila, unit tests, JaCoCo >= 90% de líneas y formato
bash scripts/quality-gate.sh # además verifica reportes y ejecuta unit tests de los hooks
```

Reporte de cobertura: `target/site/jacoco/index.html`. Resultados unitarios:
`target/surefire-reports/`. JaCoCo mide todas las clases de producción, sin excluir capas.
No se incluyen pruebas de integración ni escáner de dependencias por petición del caso;
la revisión de vulnerabilidades se limita al análisis del código y la configuración propios.

## 6. Harness del agente

El código se desarrolló con **ChatGPT (asistente de ingeniería de software/Codex)**,
organizando el trabajo de forma incremental. El harness entregado está diseñado para
**Claude Code**, tal y como requiere el caso. La implementación se hizo con ChatGPT/Codex;
la revisión independiente se realiza con el subagente de Claude Code.

| Archivo | Responsabilidad |
|---|---|
| `CLAUDE.md` | Instrucciones permanentes, estándares y flujo |
| `.claude/settings.json` | Configuración de hooks PreToolUse, PostToolUse, SubagentStart y SubagentStop |
| `.claude/skills/implement-api/SKILL.md` | Desarrollo de API y lógica monetaria |
| `.claude/skills/quality-gate/SKILL.md` | Plan de pruebas, formato, revisión y publicación |
| `.claude/agents/quality-security-reviewer.md` | Subagente independiente: calidad y vulnerabilidades de código |
| `.claude/hooks/` | Recibo de revisión ligado al commit, controles y tests Python |
| `.githooks/pre-push` | Bloqueo real de Git previo al push |
| `.github/workflows/quality.yml` | Puerta reproducible CI en GitHub Actions |

**Flujo para usar el agente y publicar (Git, Python 3, [Claude Code](https://code.claude.com/docs/en/setup) autenticado y JDK 27):**

```bash
# Si descargaste el ZIP, entra a MS-TRANSFER-LIMITS e inicializa Git.
git init -b main
bash scripts/install-hooks.sh
bash scripts/quality-gate.sh
git add .
git commit -m "Implement transfer limits and agent quality harness"
claude
```

Dentro de Claude Code, permite los hooks del proyecto de confianza y solicita:

> Usa el subagente quality-security-reviewer para revisar el HEAD actual, sin modificar archivos.
> Revisa calidad, concurrencia, vulnerabilidades en código propio, OpenAPI y configuración.
> Devuelve REVIEW: PASS o REVIEW: FAIL en la primera línea según los hallazgos.

`SubagentStart` registra el HEAD limpio. En versiones recientes de Claude Code con modo
automático, `PostToolUse` captura el dictamen real de `SubagentHandback`; en modo estándar se
lee la respuesta final. `SubagentStop` genera un recibo local en Git solo si el subagente
concluye con PASS y el HEAD permanece intacto. Si hay FAIL, corrige, ejecuta
la puerta, confirma otro commit y repite la revisión. No copies ni fabriques el recibo.
El archivo no se publica; una modificación o commit nuevo invalida el dictamen.

Al hacer un `git push` normal, PreToolUse de Claude verifica que estén instalados los hooks
y exista revisión vigente; Git ejecuta `.githooks/pre-push`, que exige HEAD revisado y
ejecuta compilación, unit tests, cobertura, formato y tests del harness. Cualquier error
devuelve un código distinto de cero y bloquea el push. Los tests del harness comprueban
estos escenarios con repositorios Git temporales, no con GitHub.

Crea primero un repositorio vacío privado en GitHub (o autoriza uno público si se requiere).
Desde la terminal:

```bash
git remote add origin https://github.com/TU_USUARIO/MS-TRANSFER-LIMITS.git
git push -u origin main
```

Comparte el link con los evaluadores y otórgales acceso si es privado. Al clonar el proyecto
en otra máquina, ejecuta `bash scripts/install-hooks.sh` para habilitar el hook de Git; los
hooks locales de Git no viajan activados en un clone. La CI repite las validaciones deterministas,
sin depender de Claude Code, y publica el JAR y los reportes como artefactos del workflow. Para producción se recomienda branch protection con CI obligatoria;
los hooks locales no son una frontera infalsificable contra quien controle su propio equipo.

## 7. Estrategia de desarrollo

1. Desglosar el problema en contrato, reglas monetarias y almacenamiento. Priorizar consistencia
   transaccional como en un sistema bancario.
2. Definir el modelo cuenta/canal/día y PKs para garantizar independencia y acceso eficiente.
3. Implementar Controller → Service → Repository separando responsabilidades, con validación
   Jakarta y BigDecimal.
4. Resolver concurrencia en PostgreSQL, verificar fronteras y mensajes de rechazo con Commons Text.
5. Crear pruebas unitarias del servicio, repositorio y API sin levantar contexto Spring ni base de datos.
6. Automatizar formato Google, cobertura y compilación; empaquetar el JAR y definir Docker Compose.
7. Crear skills, subagente revisor y hooks de publicación; probar el gate de manera determinista.
8. Redactar ejemplos reproducibles y explicitar supuestos y limitaciones.

## 8. Decisiones de alcance

- Java 27.0.1.1 y Spring Boot 4.2.1: versiones GA vigentes el 30/12/2026
  ([OpenJDK](https://jdk.java.net/27/), [Spring Boot](https://spring.io/blog/2026/12/17/spring-boot-4-2-1-available-now/)).
- Persistencia PostgreSQL 18, Apache Commons Text, Maven Wrapper, JaCoCo, Spotless.
- Se usa UTC para instantes y zona configurable para el día de negocio; la respuesta reporta la fecha.
- Igualar los límites es válido; reducir el diario por debajo del acumulado no lo es.
- La llamada POST representa una validación con consumo. No es idempotente ante reintentos; en
  producción añadiría una clave de idempotencia y autenticación/autorización por cuenta/canal
  mediante el gateway. Este caso se ejecuta localmente, sin datos reales ni controles de identidad.
- El SQL de inicialización es idempotente para el ejercicio; usaría migraciones versionadas
  (Flyway/Liquibase), secretos administrados y retención de consumo en un despliegue productivo.

Consulta `docs/VALIDATION.md` para los resultados realmente verificados y las comprobaciones pendientes.
