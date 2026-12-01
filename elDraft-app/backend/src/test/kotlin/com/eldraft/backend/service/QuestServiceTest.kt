package com.eldraft.backend.service

import com.eldraft.backend.notifications.GamificationNotifier
import com.eldraft.backend.repository.PointRow
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuestServiceTest {

    /** Lanzamiento: lunes 30 de noviembre de 2026, 08:00. */
    private val launch = LocalDateTime.of(2026, 11, 30, 8, 0)
    /** Semana del 30 de noviembre al domingo 6 de diciembre. */
    private val week = LocalDate.of(2026, 11, 30)
    private val nextWeek = LocalDate.of(2026, 12, 7)
    /** Miércoles 2 de diciembre, 19:00. */
    private val start = LocalDateTime.of(2026, 12, 2, 19, 0)
    private val organizer = UUID.randomUUID()
    private val players = List(4) { UUID.randomUUID() }
    private val me = players[0]
    private val points = FakePointsRepo(since = launch)
    private val badgeRepo = FakeBadgeRepo(points)
    private val questRepo = FakeQuestRepo(points)
    private val streaks = FakeStreakRepo()

    private fun badges(at: LocalDateTime): BadgeService {
        val clock = clockAt(at)
        val notifier = GamificationNotifier(streaks, FakeUsers(emptyMap()), FakeFcm(), clock)
        return BadgeService(badgeRepo, points, QuestService(questRepo, badgeRepo, points, clock), notifier, clock)
    }

    /** Liquida los puntos y evalúa insignias y retos un minuto después. */
    private fun playAndSettle(at: LocalDateTime) {
        TrustPointsService(points, clockAt(at.plusMinutes(46))).settleDueMatches()
        badges(at.plusMinutes(47)).evaluateDue()
    }

    private fun matchWith(at: LocalDateTime = start, scan: LocalDateTime = at, lat: Double = 4.65): UUID {
        val id = points.addMatch(organizer, at)
        badgeRepo.info[id] = FakeMatchInfo(lat = lat)
        players.forEach { points.scan(id, it, scan) }
        return id
    }

    private fun north(m: Double) = 4.65 + Math.toDegrees(m / 6_371_000.0)

    private fun questRows(player: UUID = me) =
        points.rows.filter { it.second.playerId == player && it.second.reason.key.startsWith("quest_") }

    private fun quest(key: QuestKey, w: LocalDate = week) = questRepo.of(me, w).single { it.questKey == key.key }

    @Test
    fun un_reto_completo_suma_una_sola_vez() {
        questRepo.seed(me, week, QuestKey.PLAY_1, QuestKey.FAIR_PLAY_1, QuestKey.EARLY_2)
        val id = matchWith()
        playAndSettle(start)

        val done = quest(QuestKey.PLAY_1)
        assertEquals(id, done.completedConvocatoryId)
        assertEquals(listOf(id to PointReason.QUEST_EASY), questRows().map { it.first to it.second.reason })
        assertEquals(5, questRows().single().second.points)

        // Un reinicio que reevalúa el partido no vuelve a sumar.
        badgeRepo.baseMarkers.clear()
        badges(start.plusHours(2)).evaluateDue()
        assertEquals(1, questRows().size)
        assertEquals(done.completedAt, quest(QuestKey.PLAY_1).completedAt)
        val row = PointRow(me, PointReason.QUEST_EASY, 5, start.toLocalDate(), week, start)
        assertFalse(questRepo.complete(done.id, id, row, start.plusHours(3)))
    }

    @Test
    fun un_partido_completa_el_facil_y_el_medio() {
        questRepo.seed(me, week, QuestKey.EARLY_1, QuestKey.NEW_VENUE_1, QuestKey.PLAY_3)
        // Llega 10 min antes a su primera cancha: llegar antes + cancha nueva.
        val id = matchWith(scan = start.minusMinutes(10))
        playAndSettle(start)

        assertEquals(
            mapOf(PointReason.QUEST_EASY to 5, PointReason.QUEST_MEDIUM to 10),
            questRows().associate { it.second.reason to it.second.points },
        )
        assertTrue(questRows().all { it.first == id && it.second.weekStart == week })
        assertNull(quest(QuestKey.PLAY_3).completedAt)
        // Los retos no cuentan para el tope diario: ese día sigue con 1 partido con puntos base.
        assertEquals(1, points.matchesWithBasePoints(me, start.toLocalDate()))
    }

    @Test
    fun deportividad_cerrada_el_lunes_cuenta_en_la_semana_del_partido_y_suma_en_la_actual() {
        questRepo.seed(me, week, QuestKey.PLAY_1, QuestKey.FAIR_PLAY_1, QuestKey.EARLY_2)
        val sunday = LocalDateTime.of(2026, 12, 6, 18, 0)
        val id = matchWith(at = sunday)
        points.rate(id, me, 5)
        points.rate(id, me, 4)
        playAndSettle(sunday)
        assertNotNull(quest(QuestKey.PLAY_1).completedAt)
        assertNull(quest(QuestKey.FAIR_PLAY_1).completedAt, "Deportividad espera a las 24 h")

        val monday = sunday.plusHours(24)
        TrustPointsService(points, clockAt(monday)).settleDueSportsmanship()
        badges(monday.plusMinutes(1)).evaluateDueSportsmanship()

        val fair = quest(QuestKey.FAIR_PLAY_1)
        assertEquals(id, fair.completedConvocatoryId)
        val row = questRows().single { it.second.reason == PointReason.QUEST_MEDIUM }.second
        assertEquals(nextWeek, row.weekStart, "los puntos cuentan en la semana en que se otorgan")
        assertEquals(sunday.toLocalDate(), row.matchDate)
        assertTrue(questRepo.of(me, nextWeek).none { it.completedAt != null })
    }

    @Test
    fun un_reto_de_una_semana_pasada_ya_no_se_completa() {
        questRepo.seed(me, week, QuestKey.EARLY_1, QuestKey.PLAY_2, QuestKey.FAIR_PLAY_2)
        matchWith()
        playAndSettle(start)
        // El segundo partido es de la semana siguiente: no completa el "juega 2" de esta.
        val nextWednesday = start.plusWeeks(1)
        matchWith(at = nextWednesday)
        playAndSettle(nextWednesday)

        assertNull(quest(QuestKey.PLAY_2).completedAt)
        assertTrue(questRows().none { it.second.weekStart == week && it.second.reason == PointReason.QUEST_MEDIUM })
        // La semana siguiente tiene su propia asignación, guardada al evaluar.
        assertEquals(QuestRules.assign(me, nextWeek).map { it.key }.toSet(), questRepo.of(me, nextWeek).map { it.questKey }.toSet())
    }

    @Test
    fun una_semana_de_retos_da_como_mucho_30() {
        questRepo.seed(me, week, QuestKey.EARLY_1, QuestKey.PLAY_2, QuestKey.NEW_VENUE_2)
        (0L until 4L).forEach { d ->
            val at = start.minusDays(1).plusDays(d) // martes a viernes
            matchWith(at = at, scan = at.minusMinutes(5), lat = north(1000.0 * d))
            playAndSettle(at)
        }
        assertEquals(30, questRows().sumOf { it.second.points })
        assertEquals(3, questRepo.of(me, week).count { it.completedAt != null })
    }

    @Test
    fun la_temporada_muestra_los_retos_guardados_con_su_avance_sin_escribir() {
        questRepo.seed(me, week, QuestKey.EARLY_1, QuestKey.PLAY_2, QuestKey.FAIR_PLAY_2)
        matchWith(scan = start.minusMinutes(3))
        playAndSettle(start)
        val before = questRepo.rows.toList()

        val quests = QuestService(questRepo, badgeRepo, points, clockAt(start.plusHours(1))).questsFor(me, week)
        assertEquals(listOf("early_1", "play_2", "fair_play_2"), quests.map { it.key })
        assertEquals(listOf(1, 1, 0), quests.map { it.progress })
        assertEquals(listOf(1, 2, 2), quests.map { it.goal })
        assertEquals(listOf(5, 10, 15), quests.map { it.points })
        assertNotNull(quests[0].completedAt)
        assertNull(quests[1].completedAt)
        assertEquals(before, questRepo.rows)
    }
}
