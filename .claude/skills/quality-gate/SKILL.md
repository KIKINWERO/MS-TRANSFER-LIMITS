---
name: quality-gate
description: Prepara una entrega reproducible; revisa pruebas unitarias, Google Java Format, cobertura, seguridad de código, OpenAPI y hooks antes del push.
---

1. Ejecuta `./mvnw spotless:apply` y `bash scripts/quality-gate.sh`.
2. Inspecciona JaCoCo en target/site/jacoco/index.html; mínimo 90% de líneas del proyecto.
3. Comprueba contrato OpenAPI, Dockerfile y compose.yaml, sin publicar secretos.
4. Instala los hooks mediante `bash scripts/install-hooks.sh`.
5. Revisa git diff, agrega y confirma cambios en un commit. Asegúrate de que git status esté limpio.
6. Solicita al subagente quality-security-reviewer revisar el HEAD actual de forma independiente.
7. Si reporta FAIL, corrige, ejecuta la puerta, crea otro commit y pide nueva revisión.
8. Solo si la revisión es PASS y el usuario autoriza publicar, usa git push normal. No omitas hooks.
