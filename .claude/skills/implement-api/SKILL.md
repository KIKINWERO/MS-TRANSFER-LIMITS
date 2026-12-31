---
name: implement-api
description: Implementa o modifica endpoints, reglas de límites monetarios, persistencia y control de concurrencia de MS-TRANSFER-LIMITS.
---

1. Lee el contrato OpenAPI, los modelos y la regla de negocio.
2. Conserva BigDecimal, validación Jakarta Bean Validation y fechas mediante Clock.
3. Antes de leer o modificar consumo, bloquea la fila cuenta/canal en una transacción.
4. Rechaza sin consumo si se supera el límite por operación o el disponible del día.
5. Usa consultas parametrizadas. No registres datos personales ni secretos.
6. Actualiza OpenAPI y agrega pruebas unitarias de caso exitoso, fronteras, rechazo y orden de las operaciones.
7. Ejecuta `./mvnw spotless:apply` y después `./mvnw clean verify`.
8. No agregues pruebas de integración ni escaneo de dependencias.
