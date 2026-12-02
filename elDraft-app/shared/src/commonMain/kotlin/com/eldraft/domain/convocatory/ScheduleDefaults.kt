package com.eldraft.domain.convocatory

import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.GameRules
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** Hora habitual de partido. */
private const val DEFAULT_MATCH_HOUR = 19

/** Anticipación mínima para publicar. Valor de producción; lo vigente está en `ActiveGameRules.current.createMinLeadMinutes`. */
const val MIN_HOURS_AHEAD = 1L

/**
 * Con el perfil de pruebas, el formulario sugiere el primer minuto agendable a
 * partir de ahora + esto (≈ +5 min con 2 de anticipación): deja tiempo para
 * llenar el asistente y aun así llegar pronto al partido.
 */
private const val TESTING_SUGGESTION_OFFSET_MINUTES = 3L

// La aritmética sobre LocalDateTime es agnóstica de zona (cálculo puro de
// calendario, igual que java.time.LocalDateTime.plusHours/truncatedTo): se hace
// pasando por un Instant en UTC fijo, que no tiene horario de verano, así que da
// el mismo resultado que sumar directamente sobre el reloj de pared.
private fun LocalDateTime.plusMinutes(minutesToAdd: Long): LocalDateTime =
    toInstant(TimeZone.UTC).plus(minutesToAdd.minutes).toLocalDateTime(TimeZone.UTC)

private fun LocalDateTime.plusHours(hoursToAdd: Long): LocalDateTime =
    toInstant(TimeZone.UTC).plus(hoursToAdd.hours).toLocalDateTime(TimeZone.UTC)

private fun LocalDateTime.plusOneDay(): LocalDateTime =
    LocalDateTime(date.plus(1, DateTimeUnit.DAY), time)

private fun LocalDateTime.truncatedToHour(): LocalDateTime = LocalDateTime(date, LocalTime(hour, 0))

/** Límite estricto: un partido agendable debe ser posterior a esto. */
private fun GameRules.earliestLimit(now: LocalDateTime): LocalDateTime =
    now.plusMinutes(createMinLeadMinutes.toLong())

/** [isSchedulable] con las reglas vigentes ([ActiveGameRules.current]). */
fun isSchedulable(scheduledAt: LocalDateTime, now: LocalDateTime): Boolean =
    isSchedulable(scheduledAt, now, ActiveGameRules.current)

/** Regla estricta: el partido debe ser posterior a [now] + `createMinLeadMinutes` (1 h en producción). */
fun isSchedulable(scheduledAt: LocalDateTime, now: LocalDateTime, rules: GameRules): Boolean =
    scheduledAt > rules.earliestLimit(now)

/** [earliestSchedulable] con las reglas vigentes ([ActiveGameRules.current]). */
fun earliestSchedulable(now: LocalDateTime): LocalDateTime =
    earliestSchedulable(now, ActiveGameRules.current)

/**
 * Primer minuto exacto (segundos y nanos en 0) que cumple [isSchedulable]:
 * now + anticipación truncado al minuto, más un minuto (estricto a propósito).
 */
fun earliestSchedulable(now: LocalDateTime, rules: GameRules): LocalDateTime {
    val limit = rules.earliestLimit(now)
    val minute = LocalDateTime(limit.date, LocalTime(limit.hour, limit.minute))
    return minute.plusMinutes(1)
}

/** Horas habituales de partido que ofrece el selector: 6, 7 (la por defecto), 8, 9 y 10 p.m. */
val HOUR_PRESETS: List<LocalTime> = listOf(DEFAULT_MATCH_HOUR - 1, DEFAULT_MATCH_HOUR, DEFAULT_MATCH_HOUR + 1, DEFAULT_MATCH_HOUR + 2, DEFAULT_MATCH_HOUR + 3)
    .map { LocalTime(it, 0) }

/** [availableHours] con las reglas vigentes ([ActiveGameRules.current]). */
fun availableHours(date: LocalDate, now: LocalDateTime): List<LocalTime> =
    availableHours(date, now, ActiveGameRules.current)

/** Horas preset que todavía cumplen [isSchedulable] en [date]. */
fun availableHours(date: LocalDate, now: LocalDateTime, rules: GameRules): List<LocalTime> =
    HOUR_PRESETS.filter { isSchedulable(LocalDateTime(date, it), now, rules) }

/** [upcomingDays] con las reglas vigentes ([ActiveGameRules.current]). */
fun upcomingDays(now: LocalDateTime, count: Int = 14): List<LocalDate> =
    upcomingDays(now, ActiveGameRules.current, count)

/**
 * [count] días desde hoy. Hoy se omite cuando ya no admite ninguna hora: ni
 * siquiera las 23:59 cumplirían [isSchedulable]; entonces arranca en mañana.
 */
fun upcomingDays(now: LocalDateTime, rules: GameRules, count: Int = 14): List<LocalDate> {
    val todayUsable = isSchedulable(LocalDateTime(now.date, LocalTime(23, 59)), now, rules)
    val start = if (todayUsable) now.date else now.date.plus(1, DateTimeUnit.DAY)
    return List(count) { start.plus(it, DateTimeUnit.DAY) }
}

/** [withDate] con las reglas vigentes ([ActiveGameRules.current]). */
fun withDate(current: LocalDateTime, date: LocalDate, now: LocalDateTime): LocalDateTime =
    withDate(current, date, now, ActiveGameRules.current)

/**
 * Cambia el día conservando la hora actual si sigue valiendo; si no, la primera
 * hora preset válida de ese día; y si no hay ninguna, [earliestSchedulable].
 */
fun withDate(current: LocalDateTime, date: LocalDate, now: LocalDateTime, rules: GameRules): LocalDateTime {
    val kept = LocalDateTime(date, current.time)
    if (isSchedulable(kept, now, rules)) return kept
    val preset = availableHours(date, now, rules).firstOrNull() ?: return earliestSchedulable(now, rules)
    return LocalDateTime(date, preset)
}

/** [defaultScheduledAt] con las reglas vigentes ([ActiveGameRules.current]). */
fun defaultScheduledAt(now: LocalDateTime): LocalDateTime =
    defaultScheduledAt(now, ActiveGameRules.current)

/**
 * Fecha/hora sugerida al abrir el formulario. En producción, tres escalones:
 *
 *  1. Hoy a las 7 p.m., si todavía cumple la anticipación mínima.
 *  2. Si esa hora ya pasó, esta misma noche a la siguiente hora en punto: a las
 *     8:30 p.m. todavía se arma un partido para las 10.
 *  3. Solo cuando ya no cabe nada hoy —la siguiente hora se pasa de medianoche—
 *     se propone mañana a las 7 p.m.
 *
 * Con el perfil de pruebas propone el primer minuto agendable a partir de
 * ahora + 3 min (≈ +5 min): se prueba ya, no esta noche.
 *
 * [now] se inyecta solo para poder probar los bordes de la hora.
 */
fun defaultScheduledAt(now: LocalDateTime, rules: GameRules): LocalDateTime {
    if (rules.isTesting) return earliestSchedulable(now.plusMinutes(TESTING_SUGGESTION_OFFSET_MINUTES), rules)

    val todayAtDefaultHour = LocalDateTime(now.date, LocalTime(DEFAULT_MATCH_HOUR, 0))
    // Estricto a propósito: es la misma comparación que valida el formulario, así
    // que proponer un horario "justo en el límite" lo dejaría inválido de entrada.
    val earliest = rules.earliestLimit(now)
    if (todayAtDefaultHour > earliest) return todayAtDefaultHour

    val tonight = earliest.truncatedToHour().plusHours(1)
    return if (tonight.date == now.date) tonight else todayAtDefaultHour.plusOneDay()
}

/**
 * El DatePicker de Material3 no habla en instantes sino en "medianoche UTC del
 * día" de cada celda. Convertir con la zona local corre el día cuando la hora
 * local ya cae en otro día UTC: 7 p.m. en Colombia (UTC-5) son las 00:00 UTC del
 * día siguiente, y el calendario marcaba un día de más.
 *
 * Por eso aquí solo entra la FECHA y la conversión es siempre en UTC: la hora del
 * partido no participa, así que da igual si es un partido de las 8 a.m. o de las
 * 11 p.m. — los nocturnos eran justo los que se corrían.
 */
fun LocalDate.toPickerMillis(): Long = atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()

/**
 * Igual, para la fecha/hora del partido: descarta la hora ANTES de convertir, que
 * es justo el paso que faltaba. Existe para que el llamador no tenga que acordarse
 * de hacerlo (olvidarlo es el bug que corrían los partidos nocturnos).
 */
fun LocalDateTime.toPickerMillis(): Long = date.toPickerMillis()

/** Inversa de [toPickerMillis]: el día que representa la celda elegida. */
fun pickerMillisToLocalDate(millis: Long): LocalDate =
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date
