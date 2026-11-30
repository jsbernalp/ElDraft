package com.eldraft.domain.match

import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.minutes

/**
 * Fase temporal del partido respecto a su hora de inicio, calculada con la hora
 * del dispositivo. Sirve para decidir qué acciones mostrar en las cards:
 *  - [BEFORE_REPORT]   < inicio + 15 min  (recién empieza / aún no inicia)
 *  - [REPORT_WINDOW]   inicio + 15 min .. inicio + 45 min
 *  - [AFTER_END]       >= inicio + 45 min (partido considerado terminado)
 */
enum class MatchPhase { BEFORE_REPORT, REPORT_WINDOW, AFTER_END, UNKNOWN }

// Umbrales de fase del partido (minutos desde el inicio).
const val NO_SHOW_OPEN_MINUTES = 15L
const val MATCH_END_MINUTES = 45L

/** Minutos transcurridos desde la hora de inicio (negativo si aún no inicia). */
fun minutesSinceStart(
    scheduledAt: String,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Long? = runCatching {
    val start = LocalDateTime.parse(scheduledAt).toInstant(zone)
    (now - start).inWholeMinutes
}.getOrNull()

/** Fase del partido según los minutos transcurridos desde el inicio. */
fun matchPhase(
    scheduledAt: String,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): MatchPhase {
    val mins = minutesSinceStart(scheduledAt, now, zone) ?: return MatchPhase.UNKNOWN
    return when {
        mins >= MATCH_END_MINUTES -> MatchPhase.AFTER_END
        mins >= NO_SHOW_OPEN_MINUTES -> MatchPhase.REPORT_WINDOW
        else -> MatchPhase.BEFORE_REPORT
    }
}

/** True si ya pasó la ventana de tolerancia para reportar no-show (inicio + 15 min). */
fun canReportNoShowByTime(
    scheduledAt: String,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Boolean = (minutesSinceStart(scheduledAt, now, zone) ?: Long.MIN_VALUE) >= NO_SHOW_OPEN_MINUTES

/** True si el partido ya se considera terminado (inicio + 45 min). */
fun isMatchOver(
    scheduledAt: String,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): Boolean = (minutesSinceStart(scheduledAt, now, zone) ?: Long.MIN_VALUE) >= MATCH_END_MINUTES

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

// Ventana del QR de asistencia (minutos respecto al inicio). Espejo de
// AttendanceService.SCAN_OPENS_BEFORE / SCAN_CLOSES_AFTER del backend: fuera de
// ella el servidor rechaza generar y escanear (422 WINDOW_CLOSED).
const val SCAN_OPENS_BEFORE_MINUTES = 60L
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

    /** Dentro de la ventana: inicio - 60 min .. inicio + 45 min, ambos incluidos. */
    data object Open : ScanWindow()

    /** Aún no abre. [opensAt] es la hora local (zona del dispositivo) a la que abre. */
    data class NotYetOpen(val opensAt: LocalDateTime) : ScanWindow()

    /** Ya pasó inicio + 45 min. */
    data object Closed : ScanWindow()

    /** La convocatoria se canceló: el QR no abre nunca (409 CONVOCATORY_CANCELLED). */
    data object Cancelled : ScanWindow()

    /** Fecha ilegible: no se puede decidir; la UI deja la acción y decide el backend. */
    data object Unknown : ScanWindow()
}

/**
 * Estado de la ventana del QR para un partido que empieza en [scheduledAt].
 * Si se pasa [convocatoryStatus] y es `"cancelled"`, devuelve [ScanWindow.Cancelled]
 * sea la hora que sea. Compara instantes exactos (no minutos truncados) para
 * coincidir con el backend en los bordes: a 45 min 30 s del inicio ya está cerrado.
 */
fun scanWindow(
    scheduledAt: String,
    convocatoryStatus: String? = null,
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
): ScanWindow {
    if (convocatoryStatus == "cancelled") return ScanWindow.Cancelled
    val start = runCatching { LocalDateTime.parse(scheduledAt).toInstant(zone) }.getOrNull()
        ?: return ScanWindow.Unknown
    val opens = start - SCAN_OPENS_BEFORE_MINUTES.minutes
    val closes = start + SCAN_CLOSES_AFTER_MINUTES.minutes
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
