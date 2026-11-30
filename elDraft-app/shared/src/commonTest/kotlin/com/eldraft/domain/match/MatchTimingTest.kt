package com.eldraft.domain.match

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val ZONE = TimeZone.UTC
private const val SCHEDULED_AT = "2026-03-05T20:30:00"
private val START = LocalDateTime.parse(SCHEDULED_AT).toInstant(ZONE)

private fun at(minutesFromStart: Long): Instant = START.plus(minutesFromStart.minutes)

class MatchTimingTest {

    @Test
    fun minutesSinceStart_devuelveNullConFechaInvalida() {
        assertNull(minutesSinceStart("no-es-una-fecha", now = START, zone = ZONE))
    }

    @Test
    fun minutesSinceStart_esNegativoAntesDeEmpezar() {
        assertEquals(-10L, minutesSinceStart(SCHEDULED_AT, now = at(-10), zone = ZONE))
    }

    @Test
    fun hasMatchStarted_umbralEnElMinutoCero() {
        assertFalse(hasMatchStarted(SCHEDULED_AT, now = at(-1), zone = ZONE))
        assertTrue(hasMatchStarted(SCHEDULED_AT, now = at(0), zone = ZONE))
    }

    @Test
    fun canReportNoShowByTime_umbralEnElMinuto15() {
        assertFalse(canReportNoShowByTime(SCHEDULED_AT, now = at(NO_SHOW_OPEN_MINUTES - 1), zone = ZONE))
        assertTrue(canReportNoShowByTime(SCHEDULED_AT, now = at(NO_SHOW_OPEN_MINUTES), zone = ZONE))
    }

    @Test
    fun isMatchOver_umbralEnElMinuto45() {
        assertFalse(isMatchOver(SCHEDULED_AT, now = at(MATCH_END_MINUTES - 1), zone = ZONE))
        assertTrue(isMatchOver(SCHEDULED_AT, now = at(MATCH_END_MINUTES), zone = ZONE))
    }

    @Test
    fun matchPhase_recorreLasTresFasesEnOrden() {
        assertEquals(MatchPhase.BEFORE_REPORT, matchPhase(SCHEDULED_AT, now = at(0), zone = ZONE))
        assertEquals(MatchPhase.REPORT_WINDOW, matchPhase(SCHEDULED_AT, now = at(NO_SHOW_OPEN_MINUTES), zone = ZONE))
        assertEquals(MatchPhase.AFTER_END, matchPhase(SCHEDULED_AT, now = at(MATCH_END_MINUTES), zone = ZONE))
    }

    @Test
    fun arrivalOf_antes_a_la_hora_y_tarde() {
        assertEquals(Arrival.EARLY, arrivalOf(1))
        assertEquals(Arrival.ON_TIME, arrivalOf(0))
        assertEquals(Arrival.LATE, arrivalOf(-1))
        assertNull(arrivalOf(null))
    }

    @Test
    fun matchPhase_esUnknownConFechaInvalida() {
        assertEquals(MatchPhase.UNKNOWN, matchPhase("no-es-una-fecha", now = START, zone = ZONE))
    }

    @Test
    fun scanWindow_61_min_antes_aun_no_abre() {
        val w = scanWindow(SCHEDULED_AT, now = at(-61), zone = ZONE)
        assertTrue(w is ScanWindow.NotYetOpen)
    }

    @Test
    fun scanWindow_60_min_antes_ya_esta_abierto() {
        assertEquals(ScanWindow.Open, scanWindow(SCHEDULED_AT, now = at(-SCAN_OPENS_BEFORE_MINUTES), zone = ZONE))
    }

    @Test
    fun scanWindow_45_min_despues_sigue_abierto() {
        assertEquals(ScanWindow.Open, scanWindow(SCHEDULED_AT, now = at(SCAN_CLOSES_AFTER_MINUTES), zone = ZONE))
    }

    @Test
    fun scanWindow_46_min_despues_ya_cerro() {
        assertEquals(ScanWindow.Closed, scanWindow(SCHEDULED_AT, now = at(46), zone = ZONE))
    }

    @Test
    fun scanWindow_segundos_despues_del_minuto_45_ya_cerro_como_el_backend() {
        val now = at(SCAN_CLOSES_AFTER_MINUTES).plus(30.seconds)
        assertEquals(ScanWindow.Closed, scanWindow(SCHEDULED_AT, now = now, zone = ZONE))
    }

    @Test
    fun scanWindow_antes_de_abrir_informa_la_hora_de_apertura() {
        val w = scanWindow(SCHEDULED_AT, now = at(-180), zone = ZONE)
        assertEquals(ScanWindow.NotYetOpen(LocalDateTime.parse("2026-03-05T19:30:00")), w)
    }

    @Test
    fun scanWindow_convocatoria_cancelada_nunca_abre() {
        assertEquals(ScanWindow.Cancelled, scanWindow(SCHEDULED_AT, convocatoryStatus = "cancelled", now = at(0), zone = ZONE))
        assertEquals(ScanWindow.Open, scanWindow(SCHEDULED_AT, convocatoryStatus = "active", now = at(0), zone = ZONE))
    }

    @Test
    fun scanWindow_es_unknown_con_fecha_invalida() {
        assertEquals(ScanWindow.Unknown, scanWindow("no-es-una-fecha", now = START, zone = ZONE))
    }

    @Test
    fun scanWindow_solo_habilita_el_qr_abierto_o_sin_fecha_legible() {
        assertTrue(ScanWindow.Open.allowsQr)
        assertTrue(ScanWindow.Unknown.allowsQr)
        assertFalse(ScanWindow.Closed.allowsQr)
        assertFalse(ScanWindow.Cancelled.allowsQr)
        assertFalse(scanWindow(SCHEDULED_AT, now = at(-61), zone = ZONE).allowsQr)
    }
}
