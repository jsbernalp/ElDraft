package com.eldraft.domain.season

import com.eldraft.core.network.eldraftJson
import com.eldraft.data.models.LeagueCurrent
import com.eldraft.data.models.LeagueResult
import com.eldraft.data.models.LeagueStanding
import com.eldraft.data.models.Season
import com.eldraft.data.models.SeasonLeague
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeagueViewTest {

    private fun standings(n: Int) = (1..n).map {
        LeagueStanding(playerId = "p$it", name = "J$it", points = 100 - it, rank = it, isMe = it == 2)
    }

    private fun current(
        status: String = "active",
        division: String = "silver",
        today: String = "2026-12-07",
        weekEnd: String = "2026-12-13",
        minMembers: Int = 5,
        promote: Int = 3,
        demote: Int = 2,
        members: Int = 10,
        lastResult: LeagueResult? = null,
    ) = LeagueCurrent(
        status = status,
        division = division,
        today = today,
        weekStart = "2026-12-07",
        weekEnd = weekEnd,
        zoneName = "Medellín",
        minMembers = minMembers,
        promoteCount = promote,
        demoteCount = demote,
        standings = standings(members),
        lastResult = lastResult,
    )

    private fun zones(v: LeagueView) = v.rows.map { it.zone }

    @Test
    fun en_plata_suben_3_bajan_2_y_el_resto_se_queda() {
        val v = LeagueView.of(current(division = "silver", promote = 3, demote = 2, members = 10))
        assertTrue(v.counts)
        assertEquals(0, v.missingMembers)
        assertEquals(
            List(3) { StandingZone.PROMOTION } + List(5) { StandingZone.SAFE } + List(2) { StandingZone.DEMOTION },
            zones(v),
        )
        assertEquals(LeagueDivision.SILVER, v.division)
        assertEquals("Medellín", v.zoneName)
        assertTrue(v.rows[1].isMe)
    }

    @Test
    fun en_bronce_no_hay_descenso() {
        val v = LeagueView.of(current(division = "bronze", promote = 3, demote = 0, members = 8))
        assertEquals(StandingZone.PROMOTION, v.rows.first().zone)
        assertFalse(StandingZone.DEMOTION in zones(v))
        assertEquals(StandingZone.SAFE, v.rows.last().zone)
    }

    @Test
    fun en_diamante_no_hay_ascenso() {
        val v = LeagueView.of(current(division = "diamond", promote = 0, demote = 2, members = 8))
        assertFalse(StandingZone.PROMOTION in zones(v))
        assertEquals(StandingZone.DEMOTION, v.rows.last().zone)
        assertEquals(StandingZone.SAFE, v.rows.first().zone)
    }

    @Test
    fun grupo_corto_no_cuenta_y_dice_cuantos_faltan() {
        val v = LeagueView.of(current(minMembers = 5, members = 3))
        assertFalse(v.counts)
        assertEquals(2, v.missingMembers)
        assertTrue(zones(v).all { it == StandingZone.NONE })
        assertEquals(3, v.rows.size)
    }

    @Test
    fun las_filas_se_ordenan_por_puesto() {
        val c = current(members = 6).let { it.copy(standings = it.standings.reversed()) }
        assertEquals((1..6).toList(), LeagueView.of(c).rows.map { it.rank })
    }

    @Test
    fun sin_liga_activa_no_cuenta_ni_pide_miembros() {
        val v = LeagueView.of(LeagueCurrent(status = "not_joined", division = "bronze", minMembers = 5))
        assertEquals(LeagueStatus.NOT_JOINED, v.status)
        assertFalse(v.counts)
        assertEquals(0, v.missingMembers)
        assertTrue(v.rows.isEmpty())
    }

    @Test
    fun division_y_estado_desconocidos_caen_a_bronce_y_sin_unirse() {
        val v = LeagueView.of(current(status = "raro", division = "obsidiana"))
        assertEquals(LeagueDivision.BRONZE, v.division)
        assertEquals(LeagueStatus.NOT_JOINED, v.status)
        assertEquals(LeagueDivision.BRONZE, LeagueDivision.fromKey(null))
        assertEquals(LeagueStatus.PENDING, LeagueStatus.fromKey("pending"))
        assertEquals(LeagueStatus.OUTSIDE_AREA, LeagueStatus.fromKey("outside_area"))
        assertEquals(LeagueDivision.DIAMOND, LeagueDivision.fromKey("diamond"))
    }

    @Test
    fun dias_restantes_cuentan_hoy_el_lunes_son_7_y_el_domingo_1() {
        assertEquals(7, LeagueView.of(current(today = "2026-12-07")).daysLeft)
        assertEquals(4, LeagueView.of(current(today = "2026-12-10")).daysLeft)
        assertEquals(1, LeagueView.of(current(today = "2026-12-13")).daysLeft)
    }

    @Test
    fun dias_restantes_con_fechas_ilegibles_o_pasadas_son_0() {
        assertEquals(0, LeagueView.of(current(today = "")).daysLeft)
        assertEquals(0, LeagueView.of(current(today = "2026-12-14")).daysLeft)
    }

    @Test
    fun celebrar_solo_si_subio_o_bajo_y_no_lo_ha_visto() {
        fun r(outcome: String, seen: Boolean = false) = LeagueView.of(
            current(lastResult = LeagueResult("2026-11-30", outcome, "bronze", "silver", 1, "Medellín", seen)),
        ).result!!
        assertTrue(r("promoted").celebrate)
        assertTrue(r("demoted").celebrate)
        assertFalse(r("promoted", seen = true).celebrate)
        assertFalse(r("stayed").celebrate)
        assertFalse(r("void").celebrate)
        assertFalse(r("loquesea").celebrate)
        val promoted = r("promoted")
        assertEquals(LeagueDivision.BRONZE, promoted.from)
        assertEquals(LeagueDivision.SILVER, promoted.to)
        assertEquals(1, promoted.rank)
    }

    private fun resultOf(weekStart: String, outcome: String = "promoted", seen: Boolean = false) =
        LeagueView.of(
            current(lastResult = LeagueResult(weekStart, outcome, "bronze", "silver", 1, "Medellín", seen)),
        )

    @Test
    fun es_la_semana_pasada_si_el_resultado_es_de_7_dias_antes() {
        assertTrue(resultOf("2026-11-30").result!!.isLastWeek)
    }

    @Test
    fun no_es_la_semana_pasada_si_el_resultado_tiene_2_o_mas_semanas() {
        assertFalse(resultOf("2026-11-23").result!!.isLastWeek)
        assertFalse(resultOf("2026-10-05").result!!.isLastWeek)
        assertFalse(resultOf("2026-12-07").result!!.isLastWeek)
    }

    @Test
    fun con_fecha_ilegible_no_es_la_semana_pasada() {
        assertFalse(resultOf("").result!!.isLastWeek)
        assertFalse(resultOf("basura").result!!.isLastWeek)
        val sinSemanaActual = LeagueView.of(current(lastResult = LeagueResult("2026-11-30", "promoted"))
            .copy(weekStart = ""))
        assertFalse(sinSemanaActual.result!!.isLastWeek)
    }

    @Test
    fun un_ascenso_viejo_no_visto_se_celebra_aunque_no_sea_de_la_semana_pasada() {
        val v = resultOf("2026-10-05")
        assertFalse(v.result!!.isLastWeek)
        assertTrue(v.result!!.celebrate)
    }

    @Test
    fun celebracion_pendiente_es_el_resultado_si_no_esta_visto_ni_descartado() {
        val v = resultOf("2026-11-30")
        assertEquals("2026-11-30", v.pendingCelebration(emptySet())?.weekStart)
        assertEquals("2026-11-30", v.pendingCelebration(setOf("2026-11-23"))?.weekStart)
    }

    @Test
    fun celebracion_descartada_ya_no_esta_pendiente() {
        assertNull(resultOf("2026-11-30").pendingCelebration(setOf("2026-11-30")))
    }

    @Test
    fun celebracion_pendiente_es_null_si_se_quedo_o_ya_lo_vio_o_no_hay_resultado() {
        assertNull(resultOf("2026-11-30", outcome = "stayed").pendingCelebration(emptySet()))
        assertNull(resultOf("2026-11-30", seen = true).pendingCelebration(emptySet()))
        assertNull(LeagueView.of(current()).pendingCelebration(emptySet()))
    }

    @Test
    fun sin_ultimo_resultado_la_vista_no_trae_resultado() {
        assertNull(LeagueView.of(current()).result)
    }

    @Test
    fun resumen_es_null_sin_liga() {
        assertNull(LeagueSummaryView.of(Season()))
    }

    @Test
    fun resumen_expone_la_liga_y_el_resultado_sin_ver() {
        val s = Season(league = SeasonLeague("gold", "active", 2, 12, "Medellín", "promoted"))
        val v = assertNotNull(LeagueSummaryView.of(s))
        assertEquals(LeagueDivision.GOLD, v.division)
        assertEquals(LeagueStatus.ACTIVE, v.status)
        assertEquals(2, v.rank)
        assertEquals(12, v.members)
        assertEquals("Medellín", v.zoneName)
        assertEquals(LeagueOutcome.PROMOTED, v.unseenOutcome)
        assertTrue(v.hasUnseenResult)
        assertFalse(LeagueSummaryView.of(Season(league = SeasonLeague("gold", "active")))!!.hasUnseenResult)
    }

    @Test
    fun una_temporada_sin_league_deserializa() {
        val season = eldraftJson.decodeFromString<Season>("""{"streak":{"current":2}}""")
        assertNull(season.league)
        assertNull(LeagueSummaryView.of(season))
    }

    @Test
    fun una_temporada_con_league_y_campos_nuevos_deserializa() {
        val json = """{"league":{"division":"silver","status":"active","rank":3,"members":9,"campoNuevo":1}}"""
        val season = eldraftJson.decodeFromString<Season>(json)
        assertEquals(3, LeagueSummaryView.of(season)?.rank)
    }
}
