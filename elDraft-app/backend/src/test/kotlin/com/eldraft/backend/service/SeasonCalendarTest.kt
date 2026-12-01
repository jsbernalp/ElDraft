package com.eldraft.backend.service

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Semana de lunes 00:00 a domingo 23:59 (hora del backend). 2026-11-30 es lunes;
 * la semana anterior va del 23 al 29 de noviembre.
 */
class SeasonCalendarTest {

    private val lastMonday = LocalDate.of(2026, 11, 23)
    private val monday = LocalDate.of(2026, 11, 30)

    @Test
    fun domingo_23_59_pertenece_a_la_semana_que_cierra() {
        assertEquals(lastMonday, SeasonCalendar.weekStartOf(LocalDateTime.of(2026, 11, 29, 23, 59, 59)))
        assertEquals(LocalDate.of(2026, 11, 29), SeasonCalendar.weekEndOf(lastMonday))
        // [from, until) de la semana que cierra incluye el domingo 23:59.
        val scan = LocalDateTime.of(2026, 11, 29, 23, 59)
        assertTrue(!scan.isBefore(SeasonCalendar.weekFrom(lastMonday)) && scan.isBefore(SeasonCalendar.weekUntil(lastMonday)))
    }

    @Test
    fun lunes_00_00_abre_semana_nueva() {
        assertEquals(monday, SeasonCalendar.weekStartOf(LocalDateTime.of(2026, 11, 30, 0, 0)))
        assertEquals(monday, SeasonCalendar.weekUntil(lastMonday).toLocalDate())
        assertEquals(monday, SeasonCalendar.weekStartOf(LocalDate.of(2026, 12, 6)))
    }

    @Test
    fun el_cierre_vence_el_lunes_a_las_00_05_y_no_a_las_00_04() {
        assertEquals(LocalDateTime.of(2026, 11, 30, 0, 5), SeasonCalendar.closeDueAt(lastMonday))
        assertFalse(SeasonCalendar.isCloseDue(lastMonday, LocalDateTime.of(2026, 11, 30, 0, 4, 59)))
        assertTrue(SeasonCalendar.isCloseDue(lastMonday, LocalDateTime.of(2026, 11, 30, 0, 5)))
    }

    @Test
    fun horario_silencioso_21_a_8() {
        assertFalse(GameRules.PRODUCTION.isQuietHour(LocalDateTime.of(2026, 12, 4, 20, 59)))
        assertTrue(GameRules.PRODUCTION.isQuietHour(LocalDateTime.of(2026, 12, 4, 21, 0)))
        assertTrue(GameRules.PRODUCTION.isQuietHour(LocalDateTime.of(2026, 12, 5, 7, 59)))
        assertFalse(GameRules.PRODUCTION.isQuietHour(LocalDateTime.of(2026, 12, 5, 8, 0)))
    }

    @Test
    fun aviso_de_racha_solo_viernes_de_18_a_21() {
        // 2026-12-04 es viernes.
        assertFalse(GameRules.PRODUCTION.isStreakReminderWindow(LocalDateTime.of(2026, 12, 4, 17, 59)))
        assertTrue(GameRules.PRODUCTION.isStreakReminderWindow(LocalDateTime.of(2026, 12, 4, 18, 0)))
        assertTrue(GameRules.PRODUCTION.isStreakReminderWindow(LocalDateTime.of(2026, 12, 4, 20, 59)))
        assertFalse(GameRules.PRODUCTION.isStreakReminderWindow(LocalDateTime.of(2026, 12, 4, 21, 0)))
        assertFalse(GameRules.PRODUCTION.isStreakReminderWindow(LocalDateTime.of(2026, 12, 3, 18, 30)))
        assertFalse(GameRules.PRODUCTION.isStreakReminderWindow(LocalDateTime.of(2026, 12, 5, 18, 30)))
    }

    @Test
    fun semana_iso_y_plazos_de_liquidacion() {
        assertEquals(49, SeasonCalendar.isoWeek(monday))
        val start = LocalDateTime.of(2026, 12, 2, 19, 0)
        // Cierre del QR (+45) más el minuto de gracia para escaneos en vuelo.
        assertEquals(LocalDateTime.of(2026, 12, 2, 19, 46), GameRules.PRODUCTION.settleDueAt(start))
        assertEquals(LocalDateTime.of(2026, 12, 3, 19, 0), GameRules.PRODUCTION.sportsmanshipDueAt(start))
    }
}
