package com.eldraft.backend.service

import com.eldraft.backend.notifications.GamificationNotifier
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GamificationCycleTest {

    private fun runners(
        log: MutableList<GamificationStep>,
        failOn: GamificationStep? = null,
    ): Map<GamificationStep, () -> Int> = GamificationStep.entries.associateWith { step ->
        {
            log += step
            if (step == failOn) error("se cayó ${step.key}")
            step.ordinal + 1
        }
    }

    @Test
    fun corre_los_6_pasos_en_orden() = runBlocking {
        val log = mutableListOf<GamificationStep>()
        val report = GamificationCycle(runners(log)).runOnce()
        assertEquals(
            listOf(
                GamificationStep.POINTS,
                GamificationStep.BADGES,
                GamificationStep.SPORTSMANSHIP,
                GamificationStep.SPORTSMANSHIP_BADGES,
                GamificationStep.WEEKS,
                GamificationStep.STREAK_REMINDERS,
            ),
            log,
        )
        assertEquals(listOf(1, 2, 3, 4, 5, 6), report.counts.values.toList())
        assertTrue(report.failures.isEmpty())
    }

    @Test
    fun un_paso_que_lanza_no_frena_a_los_siguientes_y_queda_en_failures() = runBlocking {
        val log = mutableListOf<GamificationStep>()
        val report = GamificationCycle(runners(log, failOn = GamificationStep.SPORTSMANSHIP)).runOnce()
        assertEquals(GamificationStep.entries.toList(), log)
        assertEquals(listOf(CycleFailure(GamificationStep.SPORTSMANSHIP, "se cayó sportsmanship")), report.failures)
        assertEquals(0, report.count(GamificationStep.SPORTSMANSHIP))
        assertEquals(5, report.count(GamificationStep.WEEKS))
    }

    @Test
    fun exclusive_then_run_corre_el_bloque_antes_del_ciclo() = runBlocking {
        val log = mutableListOf<String>()
        val cycle = GamificationCycle(GamificationStep.entries.associateWith { step -> { log += step.key; 0 } })
        val (value, report) = cycle.exclusiveThenRun { log += "shift"; 42 }
        assertEquals(42, value)
        assertEquals("shift", log.first())
        assertEquals(7, log.size)
        assertTrue(report.failures.isEmpty())
    }

    @Test
    fun sin_todos_los_pasos_no_se_construye() {
        assertFailsWith<IllegalArgumentException> {
            GamificationCycle(mapOf(GamificationStep.POINTS to { 0 }))
        }
    }

    @Test
    fun el_reporte_trae_los_conteos_de_los_servicios_reales() = runBlocking {
        // Perfil de pruebas: un partido con un solo asistente ya da puntos.
        val launch = LocalDateTime.of(2026, 11, 30, 8, 0)
        val start = LocalDateTime.of(2026, 12, 2, 19, 0)
        val now = start.plusMinutes(6)
        val clock = clockAt(now)
        val rules = GameRules.TESTING
        val points = FakePointsRepo(since = launch)
        val badgeRepo = FakeBadgeRepo(points)
        val questRepo = FakeQuestRepo(points)
        val streaks = FakeStreakRepo()
        val player = UUID.randomUUID()
        val id = points.addMatch(UUID.randomUUID(), start)
        points.scan(id, player, start.minusMinutes(1))

        val notifier = GamificationNotifier(streaks, FakeUsers(emptyMap()), FakeFcm(), clock, rules)
        val cycle = GamificationCycle(
            trustPoints = TrustPointsService(points, clock, rules),
            badges = BadgeService(badgeRepo, points, QuestService(questRepo, badgeRepo, points, clock), notifier, clock, rules),
            streaks = StreakService(streaks, points, notifier, clock, rules),
        )

        val report = cycle.runOnce()
        assertEquals(1, report.count(GamificationStep.POINTS))
        assertEquals(1, report.count(GamificationStep.BADGES))
        assertEquals(0, report.count(GamificationStep.SPORTSMANSHIP))
        assertEquals(0, report.count(GamificationStep.WEEKS))
        assertTrue(report.failures.isEmpty())
        assertTrue(BadgeKey.DEBUT.key in badgeRepo.badgesOf(player).map { it.key })

        // Idempotente: una segunda vuelta no hace nada.
        val again = cycle.runOnce()
        assertEquals(0, again.counts.values.sum())
    }
}
