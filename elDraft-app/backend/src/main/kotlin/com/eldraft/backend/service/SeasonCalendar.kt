package com.eldraft.backend.service

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters

/**
 * El calendario de la temporada (capa 3a), sin dependencias: semanas, número ISO
 * y el cierre del lunes. Los plazos de liquidación y los horarios de aviso
 * dependen del perfil de reglas y viven en [GameRules].
 *
 * Todas las horas son `LocalDateTime` en la zona del backend (`app.timezone`,
 * Bogotá por defecto), la misma en la que se guardan `scheduled_at` y
 * `scanned_at`. La semana va de lunes 00:00 a domingo 23:59.
 */
object SeasonCalendar {

    /** El cierre de una semana corre el lunes siguiente a esta hora. */
    private const val CLOSE_HOUR = 0
    private const val CLOSE_MINUTE = 5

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

    /** La semana que empieza en [weekStart] se cierra el lunes siguiente a las 00:05. */
    fun closeDueAt(weekStart: LocalDate): LocalDateTime =
        weekStart.plusWeeks(1).atTime(CLOSE_HOUR, CLOSE_MINUTE)

    /** True si a [now] ya toca cerrar la semana [weekStart]. */
    fun isCloseDue(weekStart: LocalDate, now: LocalDateTime): Boolean =
        !now.isBefore(closeDueAt(weekStart))
}
