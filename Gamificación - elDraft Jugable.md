# Gamificación — elDraft jugable

> 📝 SPEC APROBADO — pendiente de implementar.
>
> Se construye en la rama compartida **`feat/gamificacion`** y se mergea a `main`
> **una sola vez, al final**. Orden: **Android** capa 1 → capa 2 → capa 3 (3a, 3b,
> 3c, 3d) → **iOS** de todo → merge a `main`.
>
> Prototipo interactivo (privado del dueño): https://claude.ai/artifact/TFqFXtgjJBEWpbykffL5Ax

La app pasa a sentirse como un juego en tres capas: **cómo se siente** cada toque
(botones con canto, mascota con gestos, sonido y vibración), **momentos de
celebración** (partido completo, resumen del partido, Cromo por niveles) y **lo
que hace volver** (racha, retos, insignias, tarjetas y liga del barrio).

## Regla de oro

**Solo suma lo que verifica el QR o califican los compañeros.** Postularse,
abrir la app o invitar gente no da puntos. La gamificación tiene que empujar a
llegar al partido, que es el problema que elDraft resuelve; si premiara la
actividad, la gente se postularía a todo y no llegaría.

---

## Decisiones

### Capa 1 — confirmadas

| Tema | Decisión |
|---|---|
| Sonido y vibración | Interruptor "Sonidos y vibración" en Perfil, **encendido por defecto**. Si el teléfono está en silencio, no suena. |
| Hojas de cuadros de la mascota | 300 px por cuadro, **WebP**, unos 3–4 MB en total. Se versionan las hojas y el script que las genera; los GIF originales no. |
| Textos de las push | Las 9 push que ya existen pasan a la **voz pícara** de la mascota. Solo texto en el backend: sin tablas ni endpoints. |
| Dónde aparece la mascota | Estados vacíos, revisión de la convocatoria e ícono grande de las push. Las celebraciones llegan en la capa 2. |

### Capa 2 — confirmadas (30 nov 2026)

| Tema | Decisión |
|---|---|
| Niveles del Cromo | **Novato** < 20 partidos · **Titular** 20 · **Crack** 40 · **Ídolo** 75 y ≥ 95 % de asistencia. Sin metales: "bronce" se lee como veredicto sobre una persona. |
| Qué es un partido jugado | `total_matches` = partidos distintos con asistencia validada por QR (antes contaba aprobaciones). Se recalcula al arrancar. |
| Cómo llega el jugador al resumen | Sin push: el QR valida a quien **escanea**, así que el escáner lleva directo al resumen. "Resumen" en la tarjeta de Mis partidos para volver después. |
| Ventana del QR | Solo se genera y se escanea de 60 min antes a 45 min después del inicio, nunca en un partido cancelado. Quien no escanea a tiempo no puede calificar después: sin QR no hay partido verificado. |
| Partido completo | Lo decide el backend: la aprobación que deja en 0 los cupos contando solo aprobados. No se escribe `status = 'full'` ni se bloquean aprobaciones de más. Si lo llena un "Voy" del equipo (aprobación automática), el organizador lo recibe por push `match_filled`. |
| Compartir alineación | Fuera de la capa 2. |
| Cromo | Inclinación con giroscopio. Holográfico (solo Ídolo) con AGSL en Android 13+ y degradado en versiones anteriores. |

### Capa 3a — confirmadas (30 nov 2026)

Puntos, semana, racha, anti-trampa, avisos y "Dónde vive" de la tabla de abajo, tal cual. Además:

| Tema | Decisión |
|---|---|
| Organizador | Gana los **+15** solo si **escaneó** el QR y el partido tuvo ≥ 4 asistencias contando la suya. |
| Compañerismo | Promedio de Deportividad recibido en ese partido, con **≥ 2 calificaciones**. Se calcula una vez, 24 h después del inicio; las notas posteriores cuentan para el Cromo, no para los puntos. |
| Cuándo se reparten | Un minuto después de cerrar la ventana del QR (inicio + 46 min), cuando ya no se puede escanear ni cancelar; el minuto de gracia evita perder un escaneo del último instante. Antes, el resumen muestra los puntos **en juego** y "Van N de M". |
| Tope diario | Se reparte en orden de hora del partido: cuentan los dos primeros del día. El compañerismo solo se da en partidos que ya dieron puntos base. |
| Sin retroactividad | El backend guarda una vez `points_since` al arrancar; solo cuentan partidos posteriores. |
| Semana de una asistencia | La del escaneo (`scanned_at`). Los puntos cuentan en la semana en que se otorgan. |
| Comodín | Automático al cerrar la semana, sin botón "Usar". |
| Calificaciones mínimas | Cuentan calificadores distintos, no filas. |

### Capa 3b — confirmadas (1 dic 2026)

Insignias y retos. Donde el bloque "3b. Insignias y retos" de más abajo diga otra cosa, manda esta tabla.

| Tema | Decisión |
|---|---|
| Partido verificado | El que le dio **puntos base** al jugador (asistencia, llegar antes u organizar). Hereda toda la anti-trampa de la 3a: ≥ 4 asistencias, tope de 2 por día, no cancelado, posterior al lanzamiento y organizador solo si escaneó. No se usa `total_matches`. Cada insignia lo dice: "Cuentan los partidos que te dieron puntos". |
| Sin retroactividad | El mismo `points_since` de la 3a: "Debut en la temporada". |
| Insignias | **Debut** 1 partido · **Salvavidas** 1: postulación aprobada creada a menos de 60 min del inicio (vale aunque ya hubiera empezado; incluye el "Voy" del equipo; el organizador no puede) · **Trotamundos** 5 canchas (cancha = ubicación a más de 300 m de todas las ya contadas, en orden cronológico) · **Recochero** 10 partidos en Recocha · **Puntual** 5 escaneos antes de la hora, misma regla que los +10 (el organizador cuenta) · **Muro** 10 partidos de arquero según su postulación (el organizador no puede) · **Organizador de hierro** 10 partidos organizados, acumulado (cancelar no reinicia) · **Compañero de oro** 10 partidos, no seguidos, con Deportividad recibida ≥ 4,8 de ≥ 2 calificadores, con la foto de las 24 h · **Madrugador** 3 partidos que empiezan antes de las 8 a. m. |
| Cuándo se evalúan | Ni al escanear ni al calificar: justo después de liquidar los puntos (inicio + 46 min), con un marcador propio por partido para retomar sin duplicar. Compañero de oro y el reto de Deportividad, una sola vez tras el compañerismo de las 24 h. El cierre semanal no evalúa nada. |
| Resumen del partido | Antes de evaluar muestra las insignias **en juego** (si el partido llega a 4); después, las que se ganaron con ese partido. |
| Retos | Catálogo en el backend. 3 por jugador y semana, uno por nivel y de familias distintas: fácil **+5** (jugar 1, llegar antes 1), media **+10** (jugar 2, cancha nueva 1, Deportividad ≥ 4,5 en 1), difícil **+15** (jugar 3, llegar antes 2, Deportividad en 2, cancha nueva 2). Máximo +30 por semana. Asignación determinista (CRC32 de jugador, semana y nivel); Tu temporada la calcula sin guardarla, y se guarda la primera vez que un partido evalúa retos esa semana. |
| Semana de un reto | La del primer escaneo del partido. Un reto vencido ya no se completa. El de Deportividad puede completarse el lunes (24 h) y cuenta para la semana del partido; sus puntos, como todos, cuentan en la semana en que se otorgan. Los puntos de retos no cuentan para el tope diario. |
| Aviso "insignia ganada" | Una sola push aunque se ganen varias, con las reglas de la 3a: una de gamificación al día (compartida con la racha), nunca de 9 p. m. a 8 a. m. No se aplaza: la app celebra las no vistas al entrar a Perfil, Tu temporada, Insignias o el resumen, y las marca vistas al cerrar. Completar un reto no manda push. |
| Dónde se ven | Pantalla **Insignias** (las 9: ganadas a color con fecha, bloqueadas en gris con su avance), retos y fila de insignias en **Tu temporada**, y franja de ganadas en el **Cromo** propio y en el de otros. No en las filas de postulantes. |

### Capa 3 — recomendadas (confirmar al arrancar cada entrega)

| Tema | Recomendación |
|---|---|
| Puntos de confianza | Asistencia verificada **+20** · llegar antes de la hora **+10** · compañerismo recibido ≥ 4,5 **+10** (≥ 4 **+5**) · organizar un partido que se juega sin cancelar **+15** · postularse **0**. |
| Semana | Lunes 00:00 a domingo 23:59, hora de Bogotá (`app.timezone`). |
| Racha | Una semana cuenta con ≥ 1 asistencia verificada. El **comodín** se usa solo al cerrar la semana; se empieza con 1, se gana 1 cada 4 semanas de racha, máximo 2. |
| Tarjetas | **Amarilla**: cancelar como organizador con < 20 min, o retirarse aprobado con < 1 h (reglas que ya existen). **Roja**: no presentarse. Se limpian con 2 y 4 partidos con asistencia. Se ven en el Cromo y en postulantes; **no bloquean**. **Sin retroactividad**: todos arrancan en cero el día del lanzamiento. |
| Anti-trampa | Un partido da puntos solo si tuvo ≥ 4 asistencias validadas. Máximo 2 partidos con puntos por día. El organizador gana los puntos de organizar, no los de asistencia. |
| Avisos de la mascota | Máximo 1 de gamificación por día, nunca entre 9 p. m. y 8 a. m., con canal propio para silenciarlos. |
| Dónde vive | "Tu temporada" se abre desde Perfil, con un chip de racha en el encabezado. Sin pestaña nueva. |
| Liga | Zona = celda de ~5 km donde más juega el jugador, con el nombre de la cancha más jugada ahí. Divisiones Bronce → Diamante, grupos de hasta 20, suben 3 y bajan 2. Sin liga esa semana si la zona tiene < 6 jugadores activos. Probar primero en una sola ciudad. |

---

## Rama compartida, CI y despliegue

- **Ramas.** Todo parte de `feat/gamificacion`. Cada entrega va en su propia rama
  (`feat/gamificacion-capa-1`, `-capa-2`, `-3a`…`-3d`, `-ios-*`) con PR **contra
  `feat/gamificacion`**. En la factory de GitHub, el issue de cada entrega lleva
  `Base: feat/gamificacion`.
- **CI.** Los workflows de backend, APK de Android e iOS solo corren en PRs contra
  `main`, así que los PRs internos no tienen checks automáticos. Para no perderlos:
  abrir un **PR en borrador `feat/gamificacion` → `main`** desde el principio. Cada
  merge interno dispara ahí los checks de backend, el APK de debug y el CI de iOS.
- **iOS tiene que seguir compilando** aunque no reciba features hasta el final.
  Los cambios en `shared` son aditivos; si uno cambia una firma que iOS ya usa
  (p. ej. lo que devuelve aprobar una postulación), se ajusta la llamada en Swift
  lo mínimo para compilar. El CI de iOS del PR en borrador lo vigila.
- **Despliegue.** Railway despliega solo desde `main`, así que nada del backend
  nuevo llega a producción hasta el merge final. Mientras tanto se prueba contra el
  backend local (skill `backend-local`). Antes del merge final: respaldo de la base
  (`backup-db.yml`). El esquema es aditivo (tablas nuevas y columnas con default),
  así que el arranque las crea solo.
- **Mantenerla al día.** Traer `main` a `feat/gamificacion` cada vez que `main`
  reciba algo, para que el merge final no junte todos los conflictos.
- Las entregas van **en secuencia**: si la base recibe commits mientras una entrega
  corre en la factory, hay que volver a aprobarla o rebasear a mano.

## Cómo se ejecuta cada entrega

1. **`/feature`** con el alcance de la entrega y estas decisiones. El `planificador`
   lee el código y afina las tareas. ✋ Aprobación del plan.
2. **`impl-backend` → `impl-shared` → `impl-android`**, cada uno con su control en
   verde (`-PbackendOnly :backend:test`, `:shared:testDebugUnitTest`,
   `:androidApp:testDebugUnitTest` + `check-design-tokens.sh`).
3. **`revisor`** sobre el diff, luego commit con la skill `commit`. ✋ Aprobación.
4. PR contra `feat/gamificacion`.

Al terminar todo Android: **`/paridad`** por capa (auditor → ✋ alcance →
portador → ✋ commit). Pasadas extra: `barrendero` al cerrar la capa 1 y
`cazador-tests` al cerrar la capa 3.

La sesión se abre **dentro de `elDraft-app/`** para que los subagentes y los
comandos queden registrados.

## Subagentes y esfuerzo

| Subagente | Modelo | Capa 1 | Capa 2 | Capa 3 | iOS (al final) | Por qué |
|---|---|---|---|---|---|---|
| `planificador` | opus | high | high | **xhigh** | — | La capa 3 define puntos, semanas y tablas; sin migraciones, un error de diseño sale caro. |
| `impl-backend` | opus | low | medium | **xhigh** | — | Capa 1: textos. Capa 2: un endpoint y una push. Capa 3: tablas, cierre semanal idempotente y anti-trampa. |
| `impl-shared` | opus | medium | high | high | — | La lógica de la mascota es pequeña; niveles, resumen y temporada tienen reglas con bordes. |
| `impl-android` | opus | high | high | high | — | La capa 1 toca casi todas las pantallas (34 botones) y suma el reproductor de la mascota. |
| `revisor` | opus | high | high | **xhigh** | high | En la capa 3 hay más formas de equivocarse (esquema, StatusPages, `@Throws`, registros de DI). |
| `auditor-paridad` | sonnet | — | — | — | **high** | Al final el hueco abarca tres capas y la convocatoria en cuatro pasos. |
| `portador-ios` | opus | — | — | — | high | Estilo de botón propio, reproductor en SwiftUI, vibración, giroscopio y shader Metal. |
| `barrendero` | sonnet | medium | — | — | — | Botones Material y literales que hayan quedado. |
| `cazador-tests` | sonnet | — | — | medium | — | Cubrir puntos, racha y liga en el backend. |
| `actualizador-deps` | — | — | — | — | — | No se usa: el plan no necesita dependencias nuevas. |

## Lo que el plan asume del código (revisado el 30 nov 2026)

- No hay sonido ni vibración en la UI; solo el sonido de las push (`R.raw.notification_eldraft`).
- 20 `Button` y 14 `OutlinedButton` por migrar. Los 34 `TextButton` se quedan como acciones de texto.
- El jugador no se entera de que le escanearon el QR: la pantalla solo regenera el código; no hay push de asistencia ni endpoint de estado.
- `status = 'full'` aparece en filtros, pero no se encontró dónde se escribe, y `/approve` no dice si el partido se llenó.
- `total_matches` solo se vio cambiar en `NoShowRepository`: confirmar que sube con la asistencia por QR antes de usarlo para los niveles.
- `plugins/Scheduler.kt` ya corre tareas periódicas: el cierre semanal sigue ese patrón.
- `player_profiles` ya tiene `total_matches`, `attendance_pct` y `cancel_penalty_count`; existe `player_no_show_marks`.
- El backend no depende de `shared`: los catálogos de insignias y retos los define el backend y `shared` replica las claves.
- iOS sigue con el formulario plegable de convocatoria, no con el de cuatro pasos.

---

## Capa 1 — Cómo se siente (Android)

```
[backend] Voz pícara en las push existentes — service/*, notifications/FcmService.kt
   Listo cuando: los 9 tipos tienen texto nuevo y ningún título pasa de 40 caracteres
   Test: los de servicios existentes en verde (ajustar los que comparan texto)

[shared] Catálogo de gestos y momentos — shared/domain/mascot/Mascot.kt
   11 gestos (cuadros de bucle y de "visita") y cada momento de la app → su gesto
   Listo cuando: todo momento resuelve a un gesto y todo rango cae en 0..29
   Test: MascotCatalogTest

[shared] Línea de tiempo de la mascota (lógica pura; iOS la usa tal cual) — shared/domain/mascot/MascotTimeline.kt
   Listo cuando: reproduce el comportamiento del prototipo
   Test: MascotTimelineTest — entrada 0→29; un cambio pasa por el cuadro 0 con 5 pasos de fundido;
         el bucle nunca sale de su rango; la visita llega a su cuadro y vuelve

[assets] Hojas de cuadros de los 11 gestos — res/drawable-nodpi/mascot_*.webp + scripts/mascot-sprites.sh
   Listo cuando: el script las regenera desde los GIF y el APK crece menos de 5 MB

[assets] Sonidos cortos — res/raw/sfx_*.ogg (toque, aprobado, QR, insignia, cancelado, fanfarria)
   Listo cuando: suenan como el prototipo, cada uno < 30 KB; el silbato se reutiliza

[android] Tokens de profundidad — ui/theme/ElDraftDepth.kt, ElDraftTheme.depth, colores de canto
   Listo cuando: check-design-tokens.sh en verde
   Test: no aplica (declaración)

[android] Sonido y vibración + interruptor — ui/feedback/Feedback.kt, DataStore, ProfileTabScreen, strings
   Listo cuando: con el interruptor apagado o el teléfono en silencio no suena nada
   Test: FeedbackPolicyTest — la regla de "¿suena?"

[android] ElDraftButton (primario, éxito, secundario, peligro, fantasma, redondo) — ui/components/ElDraftButton.kt
   Listo cuando: las 6 variantes y el deshabilitado en preview; TalkBack lo anuncia como botón

[android] Migrar los 20 Button y 14 OutlinedButton — ui/screens, ui/map, ui/components
   Listo cuando: no queda ninguno fuera de ElDraftButton
   Test: suites de ViewModels en verde

[android] MascotView — ui/components/MascotView.kt
   Canvas con la hoja de cuadros guiado por MascotTimeline; rebote; pausa fuera de pantalla;
   con las animaciones del sistema apagadas muestra el gesto quieto
   Listo cuando: cambiar de momento hace la transición y no gasta CPU en segundo plano

[android] Mascota en estados vacíos y en la revisión — components/StateViews.kt, createdraft/ReviewStep.kt
   Listo cuando: ningún EmptyState usa emoji y cada mascota tiene descripción accesible

[android] Progreso vivo en la convocatoria — CreateDraftScreen.kt
   Listo cuando: la barra crece con brillo y cada paso suena una nota más alta

[android] Gesto como ícono grande de las push — notifications/NotificationHelper.kt
   Listo cuando: aprobada → guiño, cancelada → triste, recordatorio → preocupado
```

**Queda fuera:** celebraciones, puntos, tablas y endpoints.

## Capa 2 — Momentos de celebración (Android)

```
[backend] /approve dice cuántos cupos quedan — PostulationService.decide, PostulationRoutes
   Listo cuando: aprobar el último cupo responde slotsLeft = 0
   Test: PostulationServiceTest — último cupo; cupo ocupado por un pendiente del equipo

[backend] total_matches sube con la asistencia por QR — AttendanceService / AttendanceRepository
   Listo cuando: escanear suma 1 una sola vez
   Test: AttendanceServiceTest — el doble escaneo no suma dos

[backend] Push attendance_validated al jugador + GET /attendance/{convocatoryId}/summary
   Responde: validado, hora del escaneo, minutos antes del inicio, partidos jugados, % de asistencia
   Listo cuando: 404 si no asistió, 403 si lo pide otro usuario
   Test: AttendanceServiceTest — minutos antes con America/Bogota; resumen ajeno; no asistió

[shared] ApprovalOutcome(filledMatch) y GetMatchSummaryUseCase — modelos, API, repo, SharedModule, IosKoin, @Throws
   Test: PostulationUseCasesTest, AttendanceUseCasesTest

[shared] Niveles del Cromo — shared/domain/profile/CromoTier.kt (nivel, avance al siguiente, ¿subió?)
   Test: CromoTierTest — bordes 19/20, 39/40, 74/75 y 94,9 % / 95 %

[android] CelebrationOverlay reutilizable — confeti, mascota celebrando, silbatazo y fanfarria

[android] ¡Partido completo! en postulantes — ApplicantsViewModel (matchFilled), ApplicantsScreen
   Test: ApplicantsViewModelTest — el último cupo activa la celebración y cualquier otro no

[android] Resumen del partido — MatchSummaryScreen + VM; QRGeneratorScreen navega al recibir la push;
          "Ver resumen" en la tarjeta de Mis partidos
   Test: MatchSummaryViewModelTest

[android] Cromo por niveles — CromoContent: marco por nivel, giroscopio, holográfico y animación al subir
          (el último nivel visto se guarda en DataStore)
```

**Queda fuera:** puntos y racha en el resumen (llegan en 3a).

## Capa 3 — Lo que hace volver (Android)

Cuatro entregas, cada una con su PR contra `feat/gamificacion`.

### 3a. Puntos de confianza y racha

```
[backend] Tablas trust_points (única por jugador+partido+motivo), streak_weeks, weekly_closures;
          current_streak, best_streak, streak_freezes en player_profiles (todas con default)
[backend] TrustPointsService — puntos al escanear, al calificar y cuando se juega un partido organizado
   Test: el doble escaneo no duplica; partido con < 4 asistencias no da puntos; tope de 2 partidos por día
[backend] Cierre semanal idempotente en Scheduler.kt (lunes 00:05, Bogotá) — racha y comodín automático
   Test: semana jugada, con comodín y sin comodín; reiniciar a mitad del cierre no duplica; domingo 23:59
[backend] Push "racha en peligro" (viernes 6 p. m.) con tope diario y horario silencioso
[backend] GET /me/season
[shared]  Modelos, API y GetSeasonUseCase (+ IosKoin, @Throws)
[android] "Tu temporada" desde Perfil; puntos y racha en el resumen del partido
```

### 3b. Insignias y retos

```
[backend] player_badges (única por jugador+insignia) y weekly_quests; catálogo de claves y metas en el backend
[backend] BadgeService evalúa al escanear, al calificar y al cerrar la semana; QuestService asigna 3 retos por semana
   Test: el borde de cada insignia; ninguna se gana dos veces; un reto completo suma una sola vez
[backend] GET /me/badges; push "insignia ganada"
[android] Pantalla de insignias con detalle y frase de la mascota; retos en Tu temporada; insignias en el Cromo
```

Insignias iniciales: Debut, Salvavidas (se postuló a un partido que arrancaba en < 1 h y llegó), Trotamundos (5 canchas), Recochero (10 recochas), Puntual (5 QR antes de la hora), Muro (10 partidos de arquero), Organizador de hierro (10 organizados sin cancelar), Compañero de oro (≥ 4,8 en compañerismo durante 10 partidos), Madrugador (3 partidos antes de las 8 a. m.).

### 3c. Tarjetas

```
[backend] player_cards — se emiten en cancelación tardía, retiro tardío y no-show; se limpian con asistencias
   Test: emisión por cada regla; limpieza con 2 y con 4; el mismo origen no emite dos veces
[android] Disciplina en Tu temporada; tarjeta visible en el Cromo y en postulantes
```

### 3d. Liga del barrio

```
[backend] leagues y league_members; asignación con el primer punto de la semana; cierre con ascensos y descensos
   Test: asignación, empates, zona con pocos jugadores, ascenso y descenso, reinicio del cierre
[backend] GET /leagues/current; push "subiste" / "bajaste"
[android] Pantalla de liga con zonas de ascenso y descenso, y animación al subir
```

**Queda fuera de la capa 3:** amigos o seguir jugadores, ligas entre ciudades, premios o pagos, retos creados por organizadores.

---

## Fase iOS (al final, con `/paridad`)

Se porta en el mismo orden, con un `/paridad` por capa y un PR por pasada contra
`feat/gamificacion`:

1. **Requisito previo:** la convocatoria en cuatro pasos y la cancha de alineación (iOS sigue con el formulario plegable).
2. **Capa 1:** `ElDraftDepth` y `ButtonStyle` con canto + reemplazo de botones; sonido (`AVAudioPlayer`) y vibración (`UIImpactFeedbackGenerator`) con interruptor en `UserDefaults`; `MascotView` con `TimelineView` + `Canvas` sobre `MascotTimeline`; hojas en Assets; claves gemelas en `Localizable.xcstrings`.
3. **Capa 2:** celebración, resumen (push nueva en `PushNotificationDelegate`), Cromo por niveles con CoreMotion y shader Metal.
4. **Capa 3:** Tu temporada, insignias, retos, tarjetas y liga.

Después: merge de `feat/gamificacion` a `main` (con respaldo previo de la base).

---

## Referencia: la mascota

Los gestos salen de 11 GIF entregados por el dueño (640 × 360, 30 cuadros a
10 fps, fondo naranja). Cada clip arranca en la misma cara base y termina en el
gesto. Recorte usado en el prototipo: cuadrado de 360 × 360 en x = 140, y = 0.
Los encuadres varían un poco entre clips: se disimula volviendo a la cara base y
fundiendo con un rebote corto al cambiar de gesto.

| Gesto | Momento de la app | Bucle (cuadros) | Visita |
|---|---|---|---|
| parpadeo | En reposo (mapa, estados vacíos) | 18–29 | 12 (parpadea) |
| tranquilo | Saludo / primera vez | 16–29 | — |
| preocupado | Faltan jugadores y el partido es pronto | 20–29 | — |
| celebrando | Partido completo, insignia, subir de nivel | 20–29 | — |
| triste | Partido cancelado | 18–29 | — |
| picaro | Racha en peligro | 18–29 | — |
| guino | Te aprobaron | 22–29 | 15 (guiña) |
| sorprendido | Partido cerca que te sirve | 16–29 | — |
| esperando | Esperando que el organizador decida | 23–29 | 15 (mira a los lados) |
| bravo | Tarjeta amarilla o roja | 14–29 | — |
| dormido | Mucho tiempo sin jugar | 14–29 | — |

Transición: volver de donde esté al cuadro 0 a ~45 fps, fundir 5 pasos con la
base del gesto nuevo (con rebote) y reproducir la entrada a ~18 fps. En bucle,
ida y vuelta a 10 fps; las visitas cada 3–6 s.

Sonidos del prototipo (sintetizados): toque, aprobado, silbatazo (ya existe),
QR leído, insignia, se cayó y fanfarria.
