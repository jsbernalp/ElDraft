package com.eldraft.domain.match

import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.GameRules
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Fase temporal del partido respecto a su hora de inicio, calculada con la hora
 * del dispositivo. Sirve para decidir qué acciones mostrar en las cards
 * (minutos de producción; con otras reglas, los de [GameRules]):
 *  - [BEFORE_REPORT]   < inicio + 15 min  (recién empieza / aún no inicia)
 *  - [REPORT_WINDOW]   inicio + 15 min .. inicio + 45 min
 *  - [AFTER_END]       >= inicio + 45 min (partido considerado terminado)
 */
enum class MatchPhase { BEFORE_REPORT, REPORT_WINDOW, AFTER_END, UNKNOWN }

// Umbrales de fase del partido (minutos desde el inicio).

/** Valor de producción; lo vigente está en `ActiveGameRules.current.noShowOpensAfterMinutes`. */
const val NO_SHOW_OPEN_MINUTES = 15L

/** Valor de producción; lo vigente está en `ActiveGameRules.current.matchEndMinutes`. */
const val MATCH_END_MINUTES = 45L

/** Valor de producción; lo vigente está en `ActiveGameRules.current.noShowClosesAfterMinutes`. */
const val NO_SHOW_CLOSES_AFTER_MINUTES = 2880L

/** Valor de producción; lo vigente está en `ActiveGameRules.current.declarationClosesAfterMinutes`. */
const val DECLARATION_CLOSES_AFTER_MINUTES = 2880L

/** Valor de producción; lo vigente está en `ActiveGameRules.current.unrecordedVisibleForMinutes`. */
const val UNRECORDED_VISIBLE_FOR_MINUTES = 1440L

/** Minutos transcurridos desde la hora de inicio (negativo si aún no inicia). */
fun minutesSinceStart(
    scheduledAt: String,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Long? = runCatching {
    val start = LocalDateTime.parse(scheduledAt).toInstant(zone)
    (now - start).inWholeMinutes
}.getOrNull()

/** Fase del partido con las reglas vigentes ([ActiveGameRules.current]). */
fun matchPhase(
    scheduledAt: String,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): MatchPhase = matchPhase(scheduledAt, ActiveGameRules.current, now, zone)

/** Fase del partido según los minutos transcurridos desde el inicio y [rules]. */
fun matchPhase(
    scheduledAt: String,
    rules: GameRules,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): MatchPhase {
    val mins = minutesSinceStart(scheduledAt, now, zone) ?: return MatchPhase.UNKNOWN
    return when {
        mins >= rules.matchEndMinutes -> MatchPhase.AFTER_END
        mins >= rules.noShowOpensAfterMinutes -> MatchPhase.REPORT_WINDOW
        else -> MatchPhase.BEFORE_REPORT
    }
}

/** [canReportNoShowByTime] con las reglas vigentes ([ActiveGameRules.current]). */
fun canReportNoShowByTime(
    scheduledAt: String,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Boolean = canReportNoShowByTime(scheduledAt, ActiveGameRules.current, now, zone)

/** True si ya pasó la tolerancia para reportar no-show (inicio + `noShowOpensAfterMinutes`; 15 en producción). */
fun canReportNoShowByTime(
    scheduledAt: String,
    rules: GameRules,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Boolean = (minutesSinceStart(scheduledAt, now, zone) ?: Long.MIN_VALUE) >= rules.noShowOpensAfterMinutes

/** [isMatchOver] con las reglas vigentes ([ActiveGameRules.current]). */
fun isMatchOver(
    scheduledAt: String,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Boolean = isMatchOver(scheduledAt, ActiveGameRules.current, now, zone)

/** True si el partido ya se considera terminado (inicio + `matchEndMinutes`; 45 en producción). */
fun isMatchOver(
    scheduledAt: String,
    rules: GameRules,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Boolean = (minutesSinceStart(scheduledAt, now, zone) ?: Long.MIN_VALUE) >= rules.matchEndMinutes

/**
 * True si el partido ya arrancó (pasó su hora de inicio). Es el umbral que usa el
 * backend para cerrar cancelar y retirarse, distinto del de "terminado": entre el
 * pitazo inicial y el minuto 45 el partido está en curso, no cerrado.
 */
fun hasMatchStarted(
    scheduledAt: String,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Boolean = (minutesSinceStart(scheduledAt, now, zone) ?: Long.MIN_VALUE) >= 0

// Ventana del QR de asistencia (minutos respecto al inicio). Espejo de la
// ventana del backend (GameRules): fuera de ella el servidor rechaza generar y
// escanear (422 WINDOW_CLOSED).

/** Valor de producción; lo vigente está en `ActiveGameRules.current.scanOpensBeforeMinutes`. */
const val SCAN_OPENS_BEFORE_MINUTES = 60L

/** Valor de producción; lo vigente está en `ActiveGameRules.current.scanClosesAfterMinutes`. */
const val SCAN_CLOSES_AFTER_MINUTES = 45L

/**
 * Si el QR de asistencia se puede generar/escanear ahora. Decide si las cards
 * habilitan "Mostrar QR" y "Ya llegué" y qué pista muestran cuando no.
 */
sealed class ScanWindow {
    /**
     * Si la UI debe habilitar "Mostrar QR" / "Ya llegué". [Unknown] cuenta como
     * habilitado: sin fecha legible no se bloquea, y el backend tiene la última palabra.
     */
    val allowsQr: Boolean get() = this == Open || this == Unknown

    /** Dentro de la ventana: inicio - 60 min .. inicio + 45 min (producción), ambos incluidos. */
    data object Open : ScanWindow()

    /** Aún no abre. [opensAt] es la hora local (zona del dispositivo) a la que abre. */
    data class NotYetOpen(val opensAt: LocalDateTime) : ScanWindow()

    /** Ya pasó el cierre (inicio + 45 min en producción). */
    data object Closed : ScanWindow()

    /** La convocatoria se canceló: el QR no abre nunca (409 CONVOCATORY_CANCELLED). */
    data object Cancelled : ScanWindow()

    /** Fecha ilegible: no se puede decidir; la UI deja la acción y decide el backend. */
    data object Unknown : ScanWindow()
}

/** [scanWindow] con las reglas vigentes ([ActiveGameRules.current]). */
fun scanWindow(
    scheduledAt: String,
    convocatoryStatus: String? = null,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): ScanWindow = scanWindow(scheduledAt, ActiveGameRules.current, convocatoryStatus, now, zone)

/**
 * Estado de la ventana del QR para un partido que empieza en [scheduledAt], con
 * los plazos de [rules]. Si se pasa [convocatoryStatus] y es `"cancelled"`,
 * devuelve [ScanWindow.Cancelled] sea la hora que sea. Compara instantes exactos
 * (no minutos truncados) para coincidir con el backend en los bordes: en
 * producción, a 45 min 30 s del inicio ya está cerrado.
 */
fun scanWindow(
    scheduledAt: String,
    rules: GameRules,
    convocatoryStatus: String? = null,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): ScanWindow {
    if (convocatoryStatus == "cancelled") return ScanWindow.Cancelled
    val start = runCatching { LocalDateTime.parse(scheduledAt).toInstant(zone) }.getOrNull()
        ?: return ScanWindow.Unknown
    val opens = start - rules.scanOpensBeforeMinutes.minutes
    val closes = start + rules.scanClosesAfterMinutes.minutes
    return when {
        now < opens -> ScanWindow.NotYetOpen(opens.toLocalDateTime(zone))
        now > closes -> ScanWindow.Closed
        else -> ScanWindow.Open
    }
}

/** Cómo llegó el jugador respecto a la hora de inicio, según su escaneo del QR. */
enum class Arrival { EARLY, ON_TIME, LATE }

/**
 * Llegada a partir de `MatchSummary.minutesBeforeStart`: > 0 antes ([Arrival.EARLY]),
 * 0 a la hora ([Arrival.ON_TIME]), < 0 tarde ([Arrival.LATE]). Null si el backend
 * no informó los minutos (la pantalla no muestra la línea de llegada).
 */
fun arrivalOf(minutesBeforeStart: Int?): Arrival? = when {
    minutesBeforeStart == null -> null
    minutesBeforeStart > 0 -> Arrival.EARLY
    minutesBeforeStart == 0 -> Arrival.ON_TIME
    else -> Arrival.LATE
}

/**
 * Estado del respaldo de asistencia de un partido, tal como lo informa el backend
 * (`attendanceRecord`: "pending" | "recorded" | "unrecorded"):
 *  - [PENDING]    aún sin escaneos ni declaración, y el plazo no venció.
 *  - [RECORDED]   hay al menos un escaneo o una declaración del organizador.
 *  - [UNRECORDED] sin registro: cero escaneos y ninguna declaración.
 *  - [UNKNOWN]    el backend no informó el campo (servidor viejo): se actúa como antes.
 */
enum class AttendanceRecord {
    PENDING, RECORDED, UNRECORDED, UNKNOWN;

    companion object {
        fun of(raw: String?): AttendanceRecord = when (raw?.lowercase()) {
            "pending" -> PENDING
            "recorded" -> RECORDED
            "unrecorded" -> UNRECORDED
            else -> UNKNOWN
        }
    }
}

/** [declarationClosesAt] con las reglas vigentes ([ActiveGameRules.current]). */
fun declarationClosesAt(
    scheduledAt: String,
    zone: TimeZone = TimeZone.currentSystemDefault(),
): LocalDateTime? = declarationClosesAt(scheduledAt, ActiveGameRules.current, zone)

/**
 * Hora local (zona del dispositivo) en que se cierra la declaración y corrección
 * de asistencia del organizador: inicio + `declarationClosesAfterMinutes` (48 h en
 * producción). Null si [scheduledAt] es ilegible.
 */
fun declarationClosesAt(
    scheduledAt: String,
    rules: GameRules,
    zone: TimeZone = TimeZone.currentSystemDefault(),
): LocalDateTime? = runCatching {
    (LocalDateTime.parse(scheduledAt).toInstant(zone) + rules.declarationClosesAfterMinutes.minutes)
        .toLocalDateTime(zone)
}.getOrNull()

/** [isDeclarationOpen] con las reglas vigentes ([ActiveGameRules.current]). */
fun isDeclarationOpen(
    scheduledAt: String,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Boolean = isDeclarationOpen(scheduledAt, ActiveGameRules.current, now, zone)

/**
 * True si el organizador aún puede declarar o corregir la asistencia: el partido
 * ya terminó y no se cumplió inicio + `declarationClosesAfterMinutes`. Pasado el
 * plazo el backend responde 422, así que la UI oculta "Asistencia". Con fecha
 * ilegible es false (no se puede afirmar que siga abierta).
 */
fun isDeclarationOpen(
    scheduledAt: String,
    rules: GameRules,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Boolean {
    if (!isMatchOver(scheduledAt, rules, now, zone)) return false
    val start = runCatching { LocalDateTime.parse(scheduledAt).toInstant(zone) }.getOrNull() ?: return false
    return now < start + rules.declarationClosesAfterMinutes.minutes
}

/**
 * Qué acciones post-partido muestra la card y cuáles deja habilitadas.
 * [unrecorded] marca el partido "sin registro": no hay acciones, solo el aviso.
 * Cuando [showRate] es true y [rateEnabled] false, la UI muestra Calificar
 * deshabilitado con su motivo debajo (patrón de `ScanWindow`).
 */
data class PostMatchActions(
    val showAttendance: Boolean,
    val attendanceEnabled: Boolean,
    val showRate: Boolean,
    val rateEnabled: Boolean,
    val unrecorded: Boolean,
    /**
     * Hasta cuándo (hora local) se puede declarar o corregir la asistencia. No nulo
     * solo cuando [showAttendance] y [attendanceEnabled]; la UI lo muestra como pista.
     */
    val attendanceUntil: LocalDateTime? = null,
) {
    companion object {
        val NONE = PostMatchActions(
            showAttendance = false,
            attendanceEnabled = false,
            showRate = false,
            rateEnabled = false,
            unrecorded = false,
        )
    }
}

/** [organizerPostMatchActions] con las reglas vigentes ([ActiveGameRules.current]). */
fun organizerPostMatchActions(
    scheduledAt: String,
    attendanceRecord: String?,
    canRate: Boolean,
    organizerNoShow: Boolean,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): PostMatchActions = organizerPostMatchActions(
    scheduledAt, attendanceRecord, canRate, organizerNoShow, ActiveGameRules.current, now, zone,
)

/**
 * Acciones post-partido del organizador. Antes del fin no hay ninguna. Tras el
 * fin: Asistencia mientras siga abierto el plazo de declaración
 * ([isDeclarationOpen]; pasado el plazo se oculta, y deshabilitada si el consenso
 * lo marcó ausente, caso en que [PostMatchActions.attendanceUntil] es null) y
 * Calificar (habilitada con [canRate]). Con registro `unrecorded` solo queda el aviso.
 * Con registro desconocido (backend viejo) Calificar queda habilitada como antes.
 */
fun organizerPostMatchActions(
    scheduledAt: String,
    attendanceRecord: String?,
    canRate: Boolean,
    organizerNoShow: Boolean,
    rules: GameRules,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): PostMatchActions {
    if (!isMatchOver(scheduledAt, rules, now, zone)) return PostMatchActions.NONE
    val record = AttendanceRecord.of(attendanceRecord)
    if (record == AttendanceRecord.UNRECORDED) return PostMatchActions.NONE.copy(unrecorded = true)
    val showAttendance = isDeclarationOpen(scheduledAt, rules, now, zone)
    val attendanceEnabled = !organizerNoShow
    return PostMatchActions(
        showAttendance = showAttendance,
        attendanceEnabled = attendanceEnabled,
        showRate = true,
        rateEnabled = record == AttendanceRecord.UNKNOWN || canRate,
        unrecorded = false,
        attendanceUntil = if (showAttendance && attendanceEnabled) declarationClosesAt(scheduledAt, rules, zone) else null,
    )
}

/** [playerPostMatchActions] con las reglas vigentes ([ActiveGameRules.current]). */
fun playerPostMatchActions(
    scheduledAt: String,
    attendanceRecord: String?,
    canRate: Boolean,
    consensusNoShow: Boolean,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): PostMatchActions = playerPostMatchActions(
    scheduledAt, attendanceRecord, canRate, consensusNoShow, ActiveGameRules.current, now, zone,
)

/**
 * Acciones post-partido del jugador aprobado. Calificar aparece tras el fin del
 * partido o apenas el consenso marca al organizador ausente ([consensusNoShow]);
 * antes de eso no hay nada. Se habilita con [canRate]; con registro `pending`
 * (incluido quien ya reportó no-show sin consenso) queda visible pero
 * deshabilitada y la UI explica el motivo. Con `unrecorded` solo queda el aviso.
 * Con registro desconocido (backend viejo) queda habilitada como antes.
 */
fun playerPostMatchActions(
    scheduledAt: String,
    attendanceRecord: String?,
    canRate: Boolean,
    consensusNoShow: Boolean,
    rules: GameRules,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): PostMatchActions {
    if (!isMatchOver(scheduledAt, rules, now, zone) && !consensusNoShow) return PostMatchActions.NONE
    val record = AttendanceRecord.of(attendanceRecord)
    if (record == AttendanceRecord.UNRECORDED) return PostMatchActions.NONE.copy(unrecorded = true)
    return PostMatchActions(
        showAttendance = false,
        attendanceEnabled = false,
        showRate = true,
        rateEnabled = record == AttendanceRecord.UNKNOWN || canRate,
        unrecorded = false,
    )
}

/** [nextMatchListRefresh] con las reglas vigentes ([ActiveGameRules.current]). */
fun nextMatchListRefresh(
    scheduledAts: List<String>,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Instant? = nextMatchListRefresh(scheduledAts, ActiveGameRules.current, now, zone)

// Desfases de reloj: cada límite de fase se revisa dos veces, justo después de
// cruzarlo y un minuto más tarde, por si el reloj del dispositivo va detrás del servidor.
private val REFRESH_MARGINS = listOf(5.seconds, 60.seconds)

/**
 * Próximo instante en que la lista de partidos cambia de fase y conviene
 * recargarla: el menor candidato posterior a [now], o null si no queda ninguno
 * (lista vacía o todo pasado). Por cada partido, los límites son: apertura del QR
 * (inicio - `scanOpensBeforeMinutes`), inicio, `noShowOpensAfterMinutes`,
 * `scanClosesAfterMinutes`, `matchEndMinutes`, `noShowClosesAfterMinutes`,
 * `declarationClosesAfterMinutes` y ese último + `unrecordedVisibleForMinutes`.
 * Cada límite aporta dos candidatos (+5 s y +60 s). Las fechas ilegibles se ignoran.
 */
fun nextMatchListRefresh(
    scheduledAts: List<String>,
    rules: GameRules,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Instant? {
    val offsets = listOf(
        -rules.scanOpensBeforeMinutes.minutes,
        0.minutes,
        rules.noShowOpensAfterMinutes.minutes,
        rules.scanClosesAfterMinutes.minutes,
        rules.matchEndMinutes.minutes,
        rules.noShowClosesAfterMinutes.minutes,
        rules.declarationClosesAfterMinutes.minutes,
        (rules.declarationClosesAfterMinutes + rules.unrecordedVisibleForMinutes).minutes,
    )
    return scheduledAts.asSequence()
        .mapNotNull { runCatching { LocalDateTime.parse(it).toInstant(zone) }.getOrNull() }
        .flatMap { start -> offsets.asSequence().map { start + it } }
        .flatMap { limit -> REFRESH_MARGINS.asSequence().map { limit + it } }
        .filter { it > now }
        .minOrNull()
}
