package com.eldraft.backend.service

import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrustPointsRulesTest {

    private val start = LocalDateTime.of(2026, 12, 2, 19, 0)
    private val organizer = UUID.randomUUID()
    private val players = List(5) { UUID.randomUUID() }

    private fun match(status: String = "active", at: LocalDateTime = start) =
        MatchFacts(organizerId = organizer, status = status, scheduledAt = at)

    /** Asistentes que escanearon a la hora exacta (sin bono de llegar antes). */
    private fun onTime(vararg ids: UUID) = ids.map { Attendee(it, start) }

    private fun pointsOf(result: MatchAwards, player: UUID) =
        result.awards.filter { it.playerId == player }.associate { it.reason to it.points }

    @Test
    fun partido_con_3_asistencias_no_da_puntos() {
        val r = TrustPointsRules.matchAwards(match(), onTime(players[0], players[1], players[2]), emptyMap())
        assertEquals(MatchPointsStatus.NOT_ENOUGH_PLAYERS, r.outcome)
        assertTrue(r.awards.isEmpty())
        assertEquals(3, r.validatedCount)
    }

    @Test
    fun con_4_da_20_a_cada_jugador() {
        val r = TrustPointsRules.matchAwards(match(), onTime(players[0], players[1], players[2], players[3]), emptyMap())
        assertEquals(MatchPointsStatus.AWARDED, r.outcome)
        players.take(4).forEach { assertEquals(mapOf(PointReason.ATTENDANCE to 20), pointsOf(r, it)) }
    }

    @Test
    fun escanear_un_segundo_antes_suma_10_y_a_la_hora_exacta_no() {
        val early = Attendee(players[0], start.minusSeconds(1))
        val r = TrustPointsRules.matchAwards(match(), listOf(early) + onTime(players[1], players[2], players[3]), emptyMap())
        assertEquals(mapOf(PointReason.ATTENDANCE to 20, PointReason.EARLY_ARRIVAL to 10), pointsOf(r, players[0]))
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), pointsOf(r, players[1]))
    }

    @Test
    fun organizador_gana_15_y_no_20_ni_10() {
        val early = Attendee(organizer, start.minusMinutes(30))
        val r = TrustPointsRules.matchAwards(match(), listOf(early) + onTime(players[0], players[1], players[2]), emptyMap())
        assertEquals(MatchPointsStatus.AWARDED, r.outcome)
        assertEquals(mapOf(PointReason.ORGANIZED to 15), pointsOf(r, organizer))
    }

    @Test
    fun organizador_sin_escaneo_no_gana_15() {
        val r = TrustPointsRules.matchAwards(match(), onTime(players[0], players[1], players[2], players[3]), emptyMap())
        assertTrue(pointsOf(r, organizer).isEmpty())
    }

    @Test
    fun cancelado_no_da_puntos() {
        val r = TrustPointsRules.matchAwards(match(status = "cancelled"), onTime(*players.toTypedArray()), emptyMap())
        assertEquals(MatchPointsStatus.CANCELLED, r.outcome)
        assertTrue(r.awards.isEmpty())
    }

    @Test
    fun tercer_partido_del_dia_no_da_puntos() {
        val attendees = onTime(players[0], players[1], players[2], players[3])
        val r = TrustPointsRules.matchAwards(match(), attendees, mapOf(players[0] to 2, players[1] to 1))
        assertTrue(pointsOf(r, players[0]).isEmpty())
        assertEquals(setOf(players[0]), r.capped)
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), pointsOf(r, players[1]))
        // El topado sigue contando como asistente del partido.
        assertEquals(4, r.validatedCount)
    }

    @Test
    fun el_partido_organizado_cuenta_para_el_tope() {
        // Mismo día: organiza uno, juega otro y el tercero ya no le da puntos.
        val perDay = mutableMapOf<UUID, Int>()
        fun play(org: UUID, attendees: List<UUID>): MatchAwards {
            val r = TrustPointsRules.matchAwards(
                MatchFacts(org, "active", start),
                attendees.map { Attendee(it, start) },
                perDay.toMap(),
            )
            r.awards.map { it.playerId }.distinct().forEach { perDay[it] = (perDay[it] ?: 0) + 1 }
            return r
        }
        val first = play(organizer, listOf(organizer, players[0], players[1], players[2]))
        assertEquals(mapOf(PointReason.ORGANIZED to 15), pointsOf(first, organizer))
        val second = play(players[4], listOf(organizer, players[3], players[4], players[1]))
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), pointsOf(second, organizer))
        val third = play(players[4], listOf(organizer, players[3], players[4], players[2]))
        assertTrue(pointsOf(third, organizer).isEmpty())
        assertTrue(organizer in third.capped)
    }

    @Test
    fun escaneo_duplicado_cuenta_una_vez() {
        val twice = listOf(Attendee(players[0], start.minusMinutes(5)), Attendee(players[0], start.plusMinutes(1)))
        val r = TrustPointsRules.matchAwards(match(), twice + onTime(players[1], players[2]), emptyMap())
        assertEquals(3, r.validatedCount)
        assertEquals(MatchPointsStatus.NOT_ENOUGH_PLAYERS, r.outcome)

        val withFourth = TrustPointsRules.matchAwards(match(), twice + onTime(players[1], players[2], players[3]), emptyMap())
        // Una sola vez, con su primer escaneo (que fue antes de la hora).
        assertEquals(mapOf(PointReason.ATTENDANCE to 20, PointReason.EARLY_ARRIVAL to 10), pointsOf(withFourth, players[0]))
        assertEquals(2, withFourth.awards.count { it.playerId == players[0] })
    }

    @Test
    fun deportividad_por_promedio() {
        assertEquals(10, TrustPointsRules.sportsmanshipPoints(4.5, 2))
        assertEquals(5, TrustPointsRules.sportsmanshipPoints(4.49, 3))
        assertEquals(5, TrustPointsRules.sportsmanshipPoints(4.0, 2))
        assertEquals(0, TrustPointsRules.sportsmanshipPoints(3.99, 5))
    }

    @Test
    fun con_menos_de_2_calificaciones_no_suma() {
        assertEquals(0, TrustPointsRules.sportsmanshipPoints(5.0, 1))
        assertEquals(0, TrustPointsRules.sportsmanshipPoints(0.0, 0))
    }

    @Test
    fun el_organizador_topado_no_gana_los_15() {
        val attendees = listOf(Attendee(organizer, start)) + onTime(players[0], players[1], players[2])
        val r = TrustPointsRules.matchAwards(match(), attendees, mapOf(organizer to 2))
        assertEquals(MatchPointsStatus.AWARDED, r.outcome)
        assertTrue(pointsOf(r, organizer).isEmpty())
        assertEquals(setOf(organizer), r.capped)
        assertEquals(4, r.validatedCount)
    }

    @Test
    fun un_partido_previo_del_dia_no_topa_y_dos_si() {
        val attendees = onTime(players[0], players[1], players[2], players[3])
        val r = TrustPointsRules.matchAwards(match(), attendees, mapOf(players[0] to 1, players[1] to 2, players[2] to 5))
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), pointsOf(r, players[0]))
        assertEquals(setOf(players[1], players[2]), r.capped)
    }

    @Test
    fun cancelado_gana_a_pocas_asistencias_y_no_marca_topados() {
        val r = TrustPointsRules.matchAwards(match(status = "cancelled"), onTime(players[0]), mapOf(players[0] to 2))
        assertEquals(MatchPointsStatus.CANCELLED, r.outcome)
        assertTrue(r.capped.isEmpty())
        assertEquals(1, r.validatedCount)
    }

    @Test
    fun los_topados_cuentan_para_el_minimo_de_4() {
        // 4 asistentes, 3 topados: el partido sigue siendo AWARDED y solo el 4.o gana.
        val attendees = onTime(players[0], players[1], players[2], players[3])
        val r = TrustPointsRules.matchAwards(match(), attendees, players.take(3).associateWith { 2 })
        assertEquals(MatchPointsStatus.AWARDED, r.outcome)
        assertEquals(listOf(players[3]), r.awards.map { it.playerId })
    }

    @Test
    fun con_el_perfil_de_pruebas_un_asistente_basta_y_no_hay_tope() {
        val r = TrustPointsRules.matchAwards(match(), onTime(players[0]), mapOf(players[0] to 9), GameRules.TESTING)
        assertEquals(MatchPointsStatus.AWARDED, r.outcome)
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), pointsOf(r, players[0]))
        assertTrue(r.capped.isEmpty())
        assertEquals(10, TrustPointsRules.sportsmanshipPoints(5.0, 1, GameRules.TESTING))
    }

    @Test
    fun los_retos_no_cuentan_para_el_tope_y_los_motivos_viajan_por_su_clave() {
        assertEquals(setOf(PointReason.ATTENDANCE, PointReason.EARLY_ARRIVAL, PointReason.ORGANIZED), PointReason.BASE)
        assertEquals(PointReason.QUEST_EASY, PointReason.forQuest(QuestTier.EASY))
        assertEquals(PointReason.QUEST_MEDIUM, PointReason.forQuest(QuestTier.MEDIUM))
        assertEquals(PointReason.QUEST_HARD, PointReason.forQuest(QuestTier.HARD))
        PointReason.entries.forEach { assertEquals(it, PointReason.fromKey(it.key)) }
        assertEquals(null, PointReason.fromKey("no_existe"))
    }
}
