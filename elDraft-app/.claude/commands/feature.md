---
description: Factory de features de elDraft — planifica, implementa backend → shared → android con un control por capa, revisa y propone el commit, con aprobación humana del plan y del commit.
argument-hint: "<pedido en lenguaje de producto>"
model: sonnet
---

Pedido: $ARGUMENTS

Orquesta la factory de features de elDraft. Tú coordinas; el trabajo lo hacen
los subagentes. Las etapas van **en secuencia**, porque cada capa consume lo que
dejó la anterior: paralelizarlas solo produce conflictos y controles que no
significan nada.

## 1. Plan — `planificador`

Lanza el subagente `planificador` con el pedido. Muéstrame su plan completo,
incluidas las preguntas abiertas.

**✋ Para aquí.** No sigas hasta que yo apruebe el plan y responda las
preguntas. Si cambio algo, vuelve a lanzar el planificador con mis respuestas
en lugar de parchear el plan tú.

## 2. Implementación por entregas

El plan aprobado parte cada fase en entregas. Recórrelas en orden (todas las de
backend, luego las de shared, luego las de android) y lanza **un subagente nuevo
por entrega** con:

- su entrega del plan, no el plan entero;
- el contrato entre capas;
- los traspasos que devolvieron las entregas anteriores, no sus transcripts.

**Modelo por entrega.** Cada entrega del plan trae una etiqueta (`decidir`,
`patrón` o `mecánica`). Lanza el subagente con el `model` y el `effort` que le
corresponden; si no la trae, usa `patrón`:

| Etiqueta | `model` | `effort` |
|---|---|---|
| `decidir` | `opus` | `high` |
| `patrón` | `sonnet` | `high` |
| `mecánica` | `haiku` | `medium` |

Si una entrega `mecánica` no deja el control en verde tras un reintento, no le
des más vueltas con Haiku: lanza un subagente nuevo en `sonnet` con lo
pendiente y el traspaso, y apúntalo en el cierre (sirve para calibrar las
etiquetas).

No le pases otra entrega a un subagente que ya terminó: seguiría cargando todo
lo que leyó, y cada turno suyo cuesta más que empezar limpio. Lo mismo para los
documentos grandes (specs de la raíz, prototipos): pásale al subagente la
sección que le toca, no la ruta al documento entero.

| Etapa | Subagente | Control que tiene que quedar en verde |
|---|---|---|
| Backend | `impl-backend` | `./gradlew -PbackendOnly :backend:test` |
| Shared | `impl-shared` | `./gradlew :shared:testDebugUnitTest` |
| Android | `impl-android` | `./gradlew :androidApp:testDebugUnitTest` + `./scripts/check-design-tokens.sh` |

Sáltate las fases que el plan no tenga. Entre entregas:

- **Comprueba el control tú mismo** si el subagente no muestra la salida. Un
  "ya pasa" sin evidencia no cuenta.
- Si un subagente devuelve **pendientes** porque la entrega resultó más grande
  de lo planeado, lanza otro subagente nuevo de la misma capa con lo pendiente y
  el traspaso.
- Si un subagente devuelve un **bloqueo** (falta algo de la capa anterior, o una
  regla de negocio sin decidir), no lo resuelvas por tu cuenta: si es de la capa
  anterior, vuelve a esa etapa; si es una decisión, pregúntamela.
- Si el control no pasa tras un reintento razonable, para y muéstrame el fallo.

## 3. Revisión — `revisor`

Lanza el subagente `revisor` sobre el diff completo. Si hay hallazgos
confirmados, lanza un subagente **nuevo** de la capa que corresponde con solo
esos hallazgos (`archivo:línea` y la regla que rompen) en `sonnet`, vuelve a
correr su control y pide una segunda revisión **en `sonnet`**, limitada a esos
hallazgos: la primera revisión ya cubrió el resto del diff. Los dudosos me los
muestras.

## 4. Commit

Carga la skill `commit` y síguela: mensaje completo, **✋ espera mi sí
explícito**, y nunca `git push`.

## 5. Cierre

Resúmeme en pocas líneas: qué se hizo por capa, qué tests se añadieron, y **qué
queda para iOS** según lo que devolvió `impl-android`, y qué entregas tuvieron
que escalar de modelo. Termina sugiriendo
`/paridad` para portarlo.
