package com.eldraft.domain.match

import com.eldraft.core.network.eldraftJson
import com.eldraft.data.models.Convocatory
import com.eldraft.data.models.MyPostulation
import com.eldraft.domain.rules.GameRules
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.decodeFromString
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

    // --- Acciones post-partido ---

    private val OVER = at(MATCH_END_MINUTES)
    private val BEFORE_END = at(MATCH_END_MINUTES - 1)

    private fun org(record: String?, canRate: Boolean = false, noShow: Boolean = false, now: Instant = OVER) =
        organizerPostMatchActions(SCHEDULED_AT, record, canRate, noShow, now = now, zone = ZONE)

    private fun player(record: String?, canRate: Boolean = false, consensus: Boolean = false, now: Instant = OVER) =
        playerPostMatchActions(SCHEDULED_AT, record, canRate, consensus, now = now, zone = ZONE)

    @Test
    fun attendanceRecord_traduce_el_texto_del_backend() {
        assertEquals(AttendanceRecord.PENDING, AttendanceRecord.of("pending"))
        assertEquals(AttendanceRecord.RECORDED, AttendanceRecord.of("recorded"))
        assertEquals(AttendanceRecord.UNRECORDED, AttendanceRecord.of("unrecorded"))
        assertEquals(AttendanceRecord.UNKNOWN, AttendanceRecord.of(null))
        assertEquals(AttendanceRecord.UNKNOWN, AttendanceRecord.of("algo-nuevo"))
    }

    @Test
    fun organizador_antes_del_fin_no_tiene_acciones() {
        for (r in listOf("pending", "recorded", "unrecorded", null)) {
            assertEquals(PostMatchActions.NONE, org(r, canRate = true, now = BEFORE_END), r.toString())
        }
    }

    @Test
    fun organizador_con_registro_declara_y_califica_segun_canRate() {
        assertEquals(
            PostMatchActions(
                showAttendance = true, attendanceEnabled = true, showRate = true, rateEnabled = true, unrecorded = false,
                attendanceUntil = LocalDateTime.parse("2026-03-07T20:30:00"),
            ),
            org("recorded", canRate = true),
        )
        assertFalse(org("recorded", canRate = false).rateEnabled)
    }

    @Test
    fun organizador_con_registro_pending_ve_las_dos_y_califica_deshabilitado() {
        val a = org("pending", canRate = false)
        assertTrue(a.showAttendance)
        assertTrue(a.attendanceEnabled)
        assertTrue(a.showRate)
        assertFalse(a.rateEnabled)
    }

    @Test
    fun organizador_ausente_por_consenso_no_puede_declarar_pero_ve_la_card() {
        val a = org("recorded", canRate = true, noShow = true)
        assertTrue(a.showAttendance)
        assertFalse(a.attendanceEnabled)
        assertTrue(a.showRate)
    }

    @Test
    fun organizador_dentro_del_plazo_ve_hasta_cuando_puede_corregir() {
        val a = org("recorded", canRate = true, now = at(DECLARATION_CLOSES_AFTER_MINUTES - 1))
        assertTrue(a.showAttendance)
        assertEquals(LocalDateTime.parse("2026-03-07T20:30:00"), a.attendanceUntil) // inicio + 48 h
    }

    @Test
    fun organizador_tras_el_plazo_no_ve_asistencia_pero_si_califica() {
        val a = org("recorded", canRate = true, now = at(DECLARATION_CLOSES_AFTER_MINUTES))
        assertFalse(a.showAttendance)
        assertNull(a.attendanceUntil)
        assertTrue(a.showRate)
        assertTrue(a.rateEnabled)
    }

    @Test
    fun organizador_ausente_por_consenso_no_tiene_fecha_limite() {
        val a = org("recorded", canRate = true, noShow = true)
        assertTrue(a.showAttendance)
        assertNull(a.attendanceUntil)
    }

    @Test
    fun organizador_sin_registro_solo_ve_el_aviso() {
        val a = org("unrecorded", canRate = true)
        assertEquals(PostMatchActions.NONE.copy(unrecorded = true), a)
    }

    @Test
    fun organizador_con_backend_viejo_conserva_el_comportamiento_de_antes() {
        val a = org(null, canRate = false)
        assertTrue(a.showAttendance)
        assertTrue(a.attendanceEnabled)
        assertTrue(a.showRate)
        assertTrue(a.rateEnabled)
        assertFalse(a.unrecorded)
        assertFalse(org(null, noShow = true).attendanceEnabled)
    }

    @Test
    fun jugador_antes_del_fin_no_tiene_acciones() {
        for (r in listOf("pending", "recorded", null)) {
            assertEquals(PostMatchActions.NONE, player(r, canRate = true, now = BEFORE_END), r.toString())
        }
    }

    @Test
    fun jugador_con_consenso_de_no_show_califica_antes_del_fin() {
        val a = player("recorded", canRate = true, consensus = true, now = BEFORE_END)
        assertTrue(a.showRate)
        assertTrue(a.rateEnabled)
        assertFalse(a.showAttendance)
    }

    @Test
    fun jugador_con_registro_califica_segun_canRate() {
        assertTrue(player("recorded", canRate = true).rateEnabled)
        assertFalse(player("recorded", canRate = false).rateEnabled)
        assertTrue(player("recorded", canRate = true).showRate)
    }

    @Test
    fun jugador_con_registro_pending_ve_calificar_deshabilitado() {
        val a = player("pending", canRate = false)
        assertTrue(a.showRate)
        assertFalse(a.rateEnabled)
        assertFalse(a.unrecorded)
    }

    @Test
    fun jugador_que_reporto_no_show_sin_consenso_sigue_viendo_calificar_deshabilitado() {
        // Decisión 9: el partido terminó, su registro sigue pending y no hay consenso.
        val a = player("pending", canRate = false, consensus = false)
        assertTrue(a.showRate)
        assertFalse(a.rateEnabled)
    }

    @Test
    fun jugador_sin_registro_solo_ve_el_aviso_tambien_con_consenso_antes_del_fin() {
        assertEquals(PostMatchActions.NONE.copy(unrecorded = true), player("unrecorded", canRate = true))
        assertEquals(
            PostMatchActions.NONE.copy(unrecorded = true),
            player("unrecorded", consensus = true, now = BEFORE_END),
        )
    }

    @Test
    fun jugador_con_backend_viejo_conserva_el_comportamiento_de_antes() {
        val a = player(null, canRate = false)
        assertTrue(a.showRate)
        assertTrue(a.rateEnabled)
        assertFalse(a.unrecorded)
        assertTrue(player(null, consensus = true, now = BEFORE_END).rateEnabled)
    }

    @Test
    fun accionesPostPartido_sin_reglas_usan_las_de_produccion() {
        assertEquals(
            organizerPostMatchActions(SCHEDULED_AT, "recorded", true, false, GameRules.PRODUCTION, OVER, ZONE),
            org("recorded", canRate = true),
        )
        assertEquals(
            playerPostMatchActions(SCHEDULED_AT, "pending", false, false, GameRules.PRODUCTION, OVER, ZONE),
            player("pending"),
        )
    }

    @Test
    fun convocatory_y_myPostulation_deserializan_el_respaldo_de_asistencia() {
        val conv = """{"id":"c","organizerId":"o","lat":1.0,"lng":2.0,"slotsNeeded":1,"positionRequired":"x",
            "format":"f","ambiente":"a","scheduledAt":"$SCHEDULED_AT","attendanceRecord":"unrecorded","canRate":true,"nuevo":1}"""
        val c = eldraftJson.decodeFromString<Convocatory>(conv)
        assertEquals("unrecorded", c.attendanceRecord)
        assertTrue(c.canRate)
        val mine = eldraftJson.decodeFromString<MyPostulation>(
            """{"id":"p","status":"approved","convocatory":$conv,"attendanceRecord":"pending","canRate":false}""",
        )
        assertEquals("pending", mine.attendanceRecord)
        assertFalse(mine.canRate)
        val old = eldraftJson.decodeFromString<MyPostulation>("""{"id":"p","status":"approved","convocatory":$conv}""")
        assertNull(old.attendanceRecord)
        assertEquals(AttendanceRecord.UNKNOWN, AttendanceRecord.of(old.attendanceRecord))
    }
}
