package com.eldraft.backend.service

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters

/**
 * El calendario de la temporada (capa 3a), sin dependencias: semanas, plazos de
 * liquidación y horarios de aviso.
 *
 * Todas las horas son `LocalDateTime` en la zona del backend (`app.timezone`,
 * Bogotá por defecto), la misma en la que se guardan `scheduled_at` y
 * `scanned_at`. La semana va de lunes 00:00 a domingo 23:59.
 */
object SeasonCalendar {

    /** El cierre de una semana corre el lunes siguiente a esta hora. */
    private const val CLOSE_HOUR = 0
    private const val CLOSE_MINUTE = 5

    /** Compañerismo: segundo reparto, a las 24 h del inicio del partido. */
    const val SPORTSMANSHIP_AFTER_HOURS = 24L

    /** Horario silencioso de los avisos de gamificación: [21:00, 08:00). */
    private const val QUIET_FROM_HOUR = 21
    private const val QUIET_UNTIL_HOUR = 8

    /** Aviso de "racha en peligro": viernes de 18:00 a 20:59. */
    private val STREAK_REMINDER_DAY = DayOfWeek.FRIDAY
    private const val STREAK_REMINDER_FROM_HOUR = 18
    private const val STREAK_REMINDER_UNTIL_HOUR = 21

    /** Lunes de la semana de [date]. */
    fun weekStartOf(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun weekStartOf(at: LocalDateTime): LocalDate = weekStartOf(at.toLocalDate())

    /** Domingo de la semana que empieza en [weekStart]. */
    fun weekEndOf(weekStart: LocalDate): LocalDate = weekStart.plusDays(6)

    /** Número de semana ISO (la que se muestra como "Semana N"). */
    fun isoWeek(date: LocalDate): Int = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)

    /** Inicio inclusivo de la semana, para filtrar por `scanned_at`. */
    fun weekFrom(weekStart: LocalDate): LocalDateTime = weekStart.atStartOfDay()

    /** Fin exclusivo de la semana (lunes siguiente 00:00). */
    fun weekUntil(weekStart: LocalDate): LocalDateTime = weekStart.plusWeeks(1).atStartOfDay()

    /**
     * Los puntos del partido se liquidan cuando cierra la ventana del QR, más el
     * margen de gracia [MatchWindows.SETTLE_GRACE] para los escaneos en vuelo.
     */
    fun settleDueAt(scheduledAt: LocalDateTime): LocalDateTime =
        scheduledAt.plus(MatchWindows.POINTS_SETTLE_AFTER)

    /** El compañerismo se reparte a las 24 h del inicio. */
    fun sportsmanshipDueAt(scheduledAt: LocalDateTime): LocalDateTime =
        scheduledAt.plusHours(SPORTSMANSHIP_AFTER_HOURS)

    /** La semana que empieza en [weekStart] se cierra el lunes siguiente a las 00:05. */
    fun closeDueAt(weekStart: LocalDate): LocalDateTime =
        weekStart.plusWeeks(1).atTime(CLOSE_HOUR, CLOSE_MINUTE)

    /** True si a [now] ya toca cerrar la semana [weekStart]. */
    fun isCloseDue(weekStart: LocalDate, now: LocalDateTime): Boolean =
        !now.isBefore(closeDueAt(weekStart))

    /** True entre las 21:00 y las 07:59: ningún aviso de gamificación sale. */
    fun isQuietHour(at: LocalDateTime): Boolean =
        at.hour >= QUIET_FROM_HOUR || at.hour < QUIET_UNTIL_HOUR

    /** True los viernes de 18:00 a 20:59. */
    fun isStreakReminderWindow(at: LocalDateTime): Boolean =
        at.dayOfWeek == STREAK_REMINDER_DAY &&
            at.hour >= STREAK_REMINDER_FROM_HOUR && at.hour < STREAK_REMINDER_UNTIL_HOUR
}
