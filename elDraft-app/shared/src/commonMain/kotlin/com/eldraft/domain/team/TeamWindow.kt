package com.eldraft.domain.team

import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.GameRules
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/** Una opción de ventana exclusiva y si se puede elegir para este partido. */
data class TeamWindowOption(val minutes: Int, val enabled: Boolean)

/**
 * Ventana exclusiva del equipo, compartida por Android e iOS. Refleja
 * `TeamPriorityService.prepareCreate` del backend (que sigue siendo la
 * autoridad y responde 400): la ventana debe CERRAR al menos
 * `teamWindowMinLeadMinutes` antes del partido (1 h en producción).
 */
object TeamWindow {
    /**
     * Opciones que ofrece el selector, en minutos. Valor de producción; lo vigente
     * está en `ActiveGameRules.current.teamWindowOptionsMinutes`.
     */
    val OPTIONS_MINUTES = listOf(30, 60, 120, 360)

    /**
     * La ventana debe cerrar al menos esto antes del partido. Valor de producción;
     * lo vigente está en `ActiveGameRules.current.teamWindowMinLeadMinutes`.
     */
    const val MIN_LEAD_MINUTES = 60

    private const val MS_PER_MINUTE = 60_000L

    /**
     * Opciones (las vigentes, [ActiveGameRules.current]) con `enabled` = true solo
     * si, empezando ahora, la ventana cierra a tiempo. [scheduledAt] y [now] son relojes de pared locales (como los manda
     * el formulario); la aritmética pasa por UTC fijo, sin horario de verano.
     */
    fun options(scheduledAt: LocalDateTime, now: LocalDateTime): List<TeamWindowOption> =
        options(scheduledAt, now, ActiveGameRules.current)

    /** [options] con las opciones y la anticipación de [rules]. */
    fun options(scheduledAt: LocalDateTime, now: LocalDateTime, rules: GameRules): List<TeamWindowOption> {
        val minutesToMatch = minutesBetween(now, scheduledAt)
        return rules.teamWindowOptionsMinutes.map {
            TeamWindowOption(it, enabled = it + rules.teamWindowMinLeadMinutes <= minutesToMatch)
        }
    }

    /** True si [minutes] sigue siendo elegible para ese horario (p. ej. tras cambiar la fecha). */
    fun isValid(minutes: Int?, scheduledAt: LocalDateTime, now: LocalDateTime): Boolean =
        isValid(minutes, scheduledAt, now, ActiveGameRules.current)

    /** [isValid] con las reglas de [rules]. */
    fun isValid(minutes: Int?, scheduledAt: LocalDateTime, now: LocalDateTime, rules: GameRules): Boolean =
        minutes != null && options(scheduledAt, now, rules).any { it.minutes == minutes && it.enabled }

    /** Minutos que faltan para [endsAt] (0 si ya pasó). Para la cuenta regresiva. */
    fun minutesLeft(endsAt: LocalDateTime, now: LocalDateTime): Int =
        minutesBetween(now, endsAt).coerceAtLeast(0).toInt()

    /** Minutos enteros de [from] a [to] (negativo si [to] es anterior). */
    private fun minutesBetween(from: LocalDateTime, to: LocalDateTime): Long {
        val ms = to.toInstant(TimeZone.UTC).toEpochMilliseconds() - from.toInstant(TimeZone.UTC).toEpochMilliseconds()
        return ms.floorDiv(MS_PER_MINUTE)
    }
}
