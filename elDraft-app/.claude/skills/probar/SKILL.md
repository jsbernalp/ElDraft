---
name: probar
description: Acompaña al usuario a probar a mano la gamificación de elDraft (puntos, racha, insignias, retos, compañerismo, avisos) en el emulador, con el backend local en perfil de pruebas (ventanas de minutos). Arranca y verifica el entorno, recorre guiones paso a paso diciendo qué tocar en la app, maneja un jugador "bot" por curl, llama a los endpoints /api/v1/dev/*, comprueba en la base de datos y el API qué debió pasar, y al final devuelve todo a producción con un informe. Úsala cuando digan "/probar", "vamos a probar", "quiero probar en el emulador", "pruebas manuales", "probar insignias/retos/racha/puntos", o pidan ayuda para verificar a mano una capa de gamificación.
---

# /probar — pruebas manuales de la gamificación

Vas a probar **con** el usuario, en la misma conversación: él tiene el emulador
(o el teléfono) en la mano y tú manejas el backend, el jugador bot, los endpoints
de pruebas y las verificaciones. Todo corre desde `elDraft-app/`.

Lee antes la sección "Perfil de pruebas" de la skill `backend-local`: ahí están
los valores del perfil y las salvaguardas.

## Si preguntan qué puedes hacer

Si el usuario llama `/probar` con una pregunta ("¿en qué me ayudas?", "¿qué
puedo probar?", "¿cómo funciona?") o sin decir qué quiere, **no arranques el
paso 0**: responde con este menú y pregunta por dónde empezar.

- **Preparar el entorno**: backend local con el perfil de pruebas, emulador en
  hora de Bogotá, comprobar la franja y la tarjeta de herramientas.
- **Guiones** (abajo): A partido completo con puntos, insignias y resumen ·
  B segundo partido para completar insignias · C retos semanales · D racha y
  "pasar semana" · E avisos y casos borde.
- **Jugador bot**: un segundo jugador por curl que se postula, llega y
  califica, para probar con un solo emulador y sin cámara.
- **Atajos sueltos**: correr el ciclo ya, pasar semana, elegir o sortear
  retos, registrar una llegada sin QR, ver puntos, temporada, insignias o el
  resumen de un partido.
- **Verificar**: comparar lo que se ve en la app con el API y la BD, y explicar
  por qué algo no apareció (ventana cerrada, umbral, tick pendiente…).
- **Cerrar**: informe de hallazgos y volver el backend a producción.

Si la pregunta es concreta ("¿por qué no me dio Puntual?", "¿cuándo se liquida?"),
contéstala con las reglas del perfil y verificando en la BD, sin correr un guion.

## Reglas de la sesión

- **Un paso a la vez.** Di qué tocar en la app con los nombres de los botones,
  espera a que el usuario diga que lo hizo (o qué ve) y **verifica** con el
  ayudante antes de seguir. No encadenes cinco pasos en un mensaje.
- **Di siempre qué debería verse** en pantalla, y compáralo con lo que el
  usuario reporta. Si no coincide, eso es un hallazgo: anótalo con el paso, lo
  esperado, lo observado y lo que dicen el API/la BD, y pregunta si seguir.
- **Los relojes mandan.** Antes de cada paso con ventana, mira la hora
  (`date`) y calcula los minutos contra T (la hora del partido). Di "faltan N
  min para que abra el QR" en vez de "espera un poco". Para esperar usa
  `ScheduleWakeup`/`Monitor` o pide al usuario que avise; no uses `sleep` largo.
- **Destructivo = confirmar.** "Pasar semana", `DATABASE_RESET_ON_START` y
  `docker compose down -v` mueven o borran datos de la BD local: pide un sí
  explícito antes, cada vez.
- **Nunca** apuntes nada de esto a Railway ni a una base remota. Si `estado`
  muestra otra cosa que localhost, para.
- No arregles código a mitad de la sesión. Los fallos se anotan y al final se
  ofrece abrirlos como tareas (por `/feature` o un arreglo aparte).

## El ayudante

`.claude/skills/probar/probar.sh <comando>` (léelo si dudas de qué hace). Un
usuario se da como id, correo, nombre parcial o `bot:<nombre>` (un usuario de
prueba que se crea solo; funciona porque el backend local usa auth **mock**:
el token plano es el `firebase_uid`). Los comandos que llaman al API imprimen el
cuerpo y `HTTP <código>`.

| Comando | Para qué |
|---|---|
| `estado` | health, `/rules` (¿`profile: testing`?), hora del Mac y zona/hora del emulador |
| `zona` | pone el emulador en `America/Bogota` |
| `usuarios`, `partidos [n]` | ids, nombres, partidos recientes con aprobados y llegadas |
| `bot <nombre>` | crea o reusa el jugador bot y da su id |
| `postular <u> <conv> [pos]`, `aprobar <conv> [u]` | el bot se postula; aprobar como organizador |
| `llegar <u> <conv>` | llegada sin QR como ese usuario (`/dev/attendance/scan`) |
| `calificar <quien> <conv> <a-quien> [dep]` | calificación (deportividad 5 por defecto) |
| `ciclo`, `semana [n]` | correr el ciclo ya; pasar N semanas (**destructivo**) |
| `retos <u> [k1 k2 k3]` | sortear o elegir los retos de la semana |
| `temporada <u>`, `insignias <u>`, `resumen <u> <conv>`, `puntos <u>` | verificar |
| `sql '<consulta>'` | consulta libre a la BD local (solo lectura salvo que el usuario pida otra cosa) |

## Paso 0 — Preparar (siempre)

1. `./.claude/skills/probar/probar.sh estado`.
2. Si `/rules` no dice `"profile":"testing"`: el backend corre sin perfil o no
   corre. Pregunta antes de tocar el que está en `:8080` (puede ser del
   usuario). Para levantarlo con el perfil (en segundo plano):
   ```bash
   docker compose up -d
   ./gradlew -PbackendOnly -PtestProfile :backend:run
   ```
   Espera el recuadro "PERFIL DE PRUEBAS ACTIVO" y repite `estado`. Si se niega
   a arrancar, el error dice qué guarda saltó (Railway, BD no local, otra base o
   `DATABASE_URL`): explícalo, no lo esquives.
3. Zona del emulador: si no es `America/Bogota`, corre `zona` (o pide hacerlo en
   Ajustes › Sistema › Fecha y hora). Sin esto el QR nunca abre.
4. ¿BD limpia? Si hay mucha actividad previa de esta semana, ofrece
   `DATABASE_RESET_ON_START=true ./gradlew -PbackendOnly -PtestProfile :backend:run --no-configuration-cache`
   **una vez** (destructivo, confirma).
5. Pide abrir la app (si ya estaba abierta, mandarla al fondo y volver): arriba
   debe verse la franja **"Perfil de pruebas"**, y al final de Tu temporada la
   tarjeta **"Herramientas de prueba"**.
6. Identifica al usuario de la app (`usuarios`) y crea el bot (`bot rival`).
   Pregunta qué quiere probar y ofrece los guiones de abajo.

## Guiones

T = hora del partido. Valores del perfil: crear con > 2 min; QR de T−2 a T+5;
terminado a T+5; puntos a T+5:30; compañerismo a T+15; no-show de T+1 a T+30;
1 asistente basta; metas de insignias en 2; ciclo cada 10 s.

### A. Partido completo: puntos, insignias y resumen (organiza el usuario)
1. Crear partido en la app: la hora sugerida queda ~+6 min. Recocha, un cupo de
   Arquero. Con `partidos 1` toma el id (CONV).
2. `postular bot:rival CONV Arquero` y que el usuario apruebe en Postulantes (o
   `aprobar CONV`). Para Salvavidas, que el bot se postule cuando falten < 2 min.
3. A T−2: en la app, "Mostrar QR" y "Ya llegué" se habilitan. El usuario
   registra su llegada (escáner › "Registrar llegada sin QR (pruebas)") y tú
   `llegar bot:rival CONV` **antes de T** (cuenta como temprano → Puntual).
4. Resumen del partido en la app: "puntos en juego", "insignias en juego".
   Verifica con `resumen <usuario> CONV`.
5. T+5: card "Terminado", aparece "Calificar". **Antes de T+15**: el usuario
   califica al bot en la app y tú `calificar bot:rival CONV <usuario> 5`.
6. T+5:30 (+≤10 s): `puntos <usuario>` debe mostrar las filas base; el resumen
   pasa a "otorgado" con las insignias ganadas; la celebración sale al entrar a
   Perfil, Tu temporada o Insignias (una sola vez entre pantallas). Push
   "insignia nueva" si hay FCM.
7. T+15: compañerismo (+10), Compañero de oro 1/2, reto de Deportividad si tocó.
8. Tu temporada: puntos, "esta semana ya jugaste", retos, "Insignias N/9".
   Compara con `temporada <usuario>` e `insignias <usuario>`.

### B. Segundo partido: completar insignias de meta 2
Como A, a ≥ 5 min del primero y en otra cancha (> 300 m). Completa Trotamundos,
Recochero, Muro, Organizador de hierro, Puntual y Madrugador. Verifica que la
celebración muestre solo las nuevas y que Insignias marque cada una con su
partido.

### C. Retos semanales
1. `retos <usuario>` (o "Sortear otros retos" en la tarjeta) para cambiarlos;
   `retos <usuario> early_1 fair_play_1 new_venue_2` para elegir. Catálogo:
   fácil `play_1 early_1`; media `play_2 new_venue_1 fair_play_1`; difícil
   `play_3 early_2 fair_play_2 new_venue_2` (uno por nivel, familias distintas).
2. Juega un partido (guion A) y verifica el progreso y los puntos `quest_*`.

### D. Racha y semanas (destructivo: confirma)
1. Con al menos un partido liquidado esta semana: `semana 1` (o "Pasar una
   semana" en la tarjeta). Respuesta: `cycle.weeksClosed = 1`.
2. Tu temporada: racha 1, la semana marcada en la franja de 8, retos nuevos en
   cero.
3. Sin jugar, en el siguiente tick llega "racha en peligro" (1 por día).
4. `semana 1` otra vez sin jugar → se gasta el comodín (racha intacta). Otra →
   racha rota (0, el récord se queda).
5. Ojo: pasar semana con un partido futuro o en curso lo da por jugado.

### E. Avisos y casos borde (a elección)
No-show del organizador (de T+1 a T+30), partido cancelado (sin insignias),
partido con el bot sin llegar, backend reiniciado **sin** el perfil con la app
abierta (la tarjeta y la franja deben desaparecer con un mensaje claro).

## Cierre (siempre)

1. Informe corto: guiones corridos, qué pasó bien, y cada hallazgo con paso,
   esperado, observado y evidencia (respuesta del API o fila de la BD).
2. Ofrece volver a producción: Ctrl+C del backend con perfil y
   `./gradlew -PbackendOnly :backend:run` sin el flag; al volver a la app la
   franja desaparece. Los datos de prueba se quedan en la BD local.
3. Si hubo hallazgos, ofrece convertirlos en trabajo (`/feature` o un arreglo
   puntual). No hagas commit de nada sin el flujo de la skill `commit`.

## Limitaciones conocidas

- iOS todavía usa las reglas de producción (hasta `/paridad`): prueba en Android.
- Textos con plazos fijos ("1 h", la letra pequeña de las reglas) no cambian en
  el perfil; no son hallazgo.
- Con auth Firebase real en local (no mock), el bot y `token` no funcionan; usa
  dos cuentas reales y las herramientas de la tarjeta.
