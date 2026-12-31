# MS-TRANSFER-LIMITS – instrucciones del proyecto

## Objetivo
Validar y consumir límites monetarios por cuenta, canal y día de forma atómica.
Mantén las capas Controller → Service → Repository, Java 27, Spring Boot 4.2.1, Maven y PostgreSQL.

## Reglas
- BigDecimal, máximo dos decimales; cantidades positivas. No uses float o double para dinero.
- SELECT FOR UPDATE y consumo en la misma transacción READ_COMMITTED; las actualizaciones
  deben adquirir el mismo bloqueo. No reemplaces este mecanismo por synchronized.
- JDBC parametrizado, sin SQL concatenado, sin logging de montos, cuentas, contraseñas o cuerpos.
- Problem Details RFC 9457; plantillas fijas Apache Commons Text con mapa, no createInterpolator().
- Contrato OpenAPI en src/main/resources/static/openapi.yaml; actualízalo junto con la API.
- No crees pruebas de integración ni ejecutes escaneo de dependencias (solicitud explícita).
  Sí revisa vulnerabilidades en código propio, configuración y SQL.
- Formato Google: ./mvnw spotless:apply. Puerta de calidad: ./mvnw clean verify (JaCoCo >= 90% líneas).

## Flujo de trabajo
1. Usa la skill /implement-api para cambios funcionales.
2. Usa /quality-gate para formatear, ejecutar pruebas unitarias y verificar el contrato.
3. Instala hooks con bash scripts/install-hooks.sh; registra cambios en un commit (árbol limpio).
4. Invoca mediante Agent al subagente quality-security-reviewer sobre ese commit. No simules su salida.
   Si falla, corrige, repite pruebas, crea nuevo commit e invoca al revisor otra vez.
5. Solo publica con git push si la revisión es PASS del HEAD actual y la puerta local pasa.
   No uses --no-verify, no alteres core.hooksPath, no fabriques recibos ni desactives verificaciones.
6. La autorización para publicar y la cuenta remota pertenecen al usuario.
