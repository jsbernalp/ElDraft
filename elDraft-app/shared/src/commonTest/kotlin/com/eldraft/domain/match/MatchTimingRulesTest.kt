package com.eldraft.domain.match

import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.GameRules
import com.eldraft.domain.rules.TESTING_RULES
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val ZONE = TimeZone.UTC
private const val SCHEDULED_AT = "2026-03-05T20:30:00"
private val START = LocalDateTime.parse(SCHEDULED_AT).toInstant(ZONE)

private fun at(minutesFromStart: Long): Instant = START.plus(minutesFromStart.minutes)

/** Las mismas funciones con las reglas del perfil de pruebas (2 / 5 / 5 / 1). */
class MatchTimingRulesTest {

    @AfterTest
    fun tearDown() = ActiveGameRules.reset()

    private fun scan(now: Instant) = scanWindow(SCHEDULED_AT, TESTING_RULES, now = now, zone = ZONE)

    @Test
    fun el_qr_abre_dos_minutos_antes_y_no_antes() {
        assertIs<ScanWindow.NotYetOpen>(scan(at(-3)))
        assertIs<ScanWindow.NotYetOpen>(scan(START - 2.minutes - 1.seconds))
        assertEquals(ScanWindow.Open, scan(at(-2)))
    }

    @Test
    fun el_qr_cierra_a_los_cinco_minutos_exactos() {
        assertEquals(ScanWindow.Open, scan(at(5)))
        assertEquals(ScanWindow.Closed, scan(START + 5.minutes + 30.seconds))
    }

    @Test
    fun el_partido_termina_a_los_cinco_minutos() {
        assertFalse(isMatchOver(SCHEDULED_AT, TESTING_RULES, now = at(4), zone = ZONE))
        assertTrue(isMatchOver(SCHEDULED_AT, TESTING_RULES, now = at(5), zone = ZONE))
    }

    @Test
    fun el_no_show_se_reporta_desde_el_minuto_uno() {
        assertFalse(canReportNoShowByTime(SCHEDULED_AT, TESTING_RULES, now = at(0), zone = ZONE))
        assertTrue(canReportNoShowByTime(SCHEDULED_AT, TESTING_RULES, now = at(1), zone = ZONE))
    }

    @Test
    fun las_fases_siguen_las_reglas_de_pruebas() {
        assertEquals(MatchPhase.BEFORE_REPORT, matchPhase(SCHEDULED_AT, TESTING_RULES, now = at(0), zone = ZONE))
        assertEquals(MatchPhase.REPORT_WINDOW, matchPhase(SCHEDULED_AT, TESTING_RULES, now = at(1), zone = ZONE))
        assertEquals(MatchPhase.AFTER_END, matchPhase(SCHEDULED_AT, TESTING_RULES, now = at(5), zone = ZONE))
    }

    @Test
    fun con_produccion_explicita_da_lo_mismo_que_la_firma_vieja() {
        for (m in listOf(-61L, -60, 0, 14, 15, 44, 45, 46)) {
            val now = at(m)
            assertEquals(isMatchOver(SCHEDULED_AT, now, ZONE), isMatchOver(SCHEDULED_AT, GameRules.PRODUCTION, now, ZONE))
            assertEquals(matchPhase(SCHEDULED_AT, now, ZONE), matchPhase(SCHEDULED_AT, GameRules.PRODUCTION, now, ZONE))
            assertEquals(
                scanWindow(SCHEDULED_AT, now = now, zone = ZONE),
                scanWindow(SCHEDULED_AT, GameRules.PRODUCTION, now = now, zone = ZONE),
            )
        }
    }

    @Test
    fun la_firma_vieja_sigue_las_reglas_vigentes_tras_la_sync() {
        assertFalse(isMatchOver(SCHEDULED_AT, now = at(5), zone = ZONE))
        ActiveGameRules.update(TESTING_RULES)
        assertTrue(isMatchOver(SCHEDULED_AT, now = at(5), zone = ZONE))
        assertTrue(canReportNoShowByTime(SCHEDULED_AT, now = at(1), zone = ZONE))
        assertEquals(ScanWindow.Open, scanWindow(SCHEDULED_AT, now = at(-2), zone = ZONE))
    }

    @Test
    fun la_declaracion_abre_al_terminar_y_cierra_a_los_treinta_minutos() {
        fun open(m: Long) = isDeclarationOpen(SCHEDULED_AT, TESTING_RULES, at(m), ZONE)
        assertFalse(open(4))
        assertTrue(open(5))
        assertTrue(open(29))
        assertFalse(open(30))
        assertFalse(isDeclarationOpen("no-es-fecha", TESTING_RULES, at(10), ZONE))
    }

    @Test
    fun declarationClosesAt_suma_el_plazo_de_las_reglas() {
        assertEquals(LocalDateTime.parse("2026-03-05T21:00:00"), declarationClosesAt(SCHEDULED_AT, TESTING_RULES, ZONE))
        assertEquals(
            LocalDateTime.parse("2026-03-07T20:30:00"),
            declarationClosesAt(SCHEDULED_AT, GameRules.PRODUCTION, ZONE),
        )
        assertEquals(null, declarationClosesAt("no-es-fecha", TESTING_RULES, ZONE))
    }

    @Test
    fun la_firma_sin_reglas_de_la_declaracion_usa_las_vigentes() {
        assertTrue(isDeclarationOpen(SCHEDULED_AT, now = at(45), zone = ZONE))
        ActiveGameRules.update(TESTING_RULES)
        assertFalse(isDeclarationOpen(SCHEDULED_AT, now = at(30), zone = ZONE))
        assertEquals(LocalDateTime.parse("2026-03-05T21:00:00"), declarationClosesAt(SCHEDULED_AT, ZONE))
    }

    private fun refresh(list: List<String>, now: Instant) = nextMatchListRefresh(list, TESTING_RULES, now, ZONE)

    @Test
    fun el_refresco_sin_partidos_es_null() {
        assertEquals(null, refresh(emptyList(), at(0)))
    }

    @Test
    fun el_refresco_apunta_al_siguiente_limite_mas_cinco_segundos() {
        // a T+4 min el siguiente límite es T+5 (fin / cierre del QR).
        assertEquals(at(5) + 5.seconds, refresh(listOf(SCHEDULED_AT), at(4)))
    }

    @Test
    fun el_refresco_reintenta_a_los_sesenta_segundos_por_desfase_de_reloj() {
        assertEquals(at(5) + 60.seconds, refresh(listOf(SCHEDULED_AT), at(5) + 10.seconds))
    }

    @Test
    fun el_refresco_llega_hasta_el_fin_de_la_visibilidad_del_sin_registro() {
        // T+30 cierra la declaración y T+40 termina el aviso "sin registro".
        assertEquals(at(40) + 5.seconds, refresh(listOf(SCHEDULED_AT), at(30) + 61.seconds))
    }

    @Test
    fun el_refresco_con_todo_pasado_es_null() {
        assertEquals(null, refresh(listOf(SCHEDULED_AT), at(40) + 61.seconds))
    }

    @Test
    fun el_refresco_con_dos_partidos_elige_el_mas_cercano() {
        val later = "2026-03-05T20:40:00" // 10 min después
        // a T+4 el partido 1 vence en T+5; el 2 abre su QR antes (inicio-2 = T+8).
        assertEquals(at(5) + 5.seconds, refresh(listOf(later, SCHEDULED_AT), at(4)))
        // a T+11 min 10 s el 1 espera T+30; el 2 (inicio T+10) ya tiene a la vista su límite T+11 + 60 s.
        assertEquals(at(11) + 60.seconds, refresh(listOf(SCHEDULED_AT, later), at(11) + 10.seconds))
    }

    @Test
    fun el_refresco_ignora_las_fechas_ilegibles() {
        assertEquals(at(5) + 5.seconds, refresh(listOf("no-es-fecha", SCHEDULED_AT), at(4)))
        assertEquals(null, refresh(listOf("no-es-fecha"), at(0)))
    }
}
