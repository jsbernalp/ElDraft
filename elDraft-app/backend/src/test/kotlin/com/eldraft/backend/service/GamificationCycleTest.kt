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
    fun corre_los_pasos_en_orden_con_el_cierre_de_liga_antes_de_asignar_y_sus_avisos_al_final() = runBlocking {
        val log = mutableListOf<GamificationStep>()
        val report = GamificationCycle(runners(log)).runOnce()
        assertEquals(
            listOf(
                GamificationStep.POINTS,
                GamificationStep.BADGES,
                GamificationStep.SPORTSMANSHIP,
                GamificationStep.SPORTSMANSHIP_BADGES,
                GamificationStep.LEAGUE_CLOSE,
                GamificationStep.LEAGUE_ASSIGN,
                GamificationStep.WEEKS,
                GamificationStep.STREAK_REMINDERS,
                GamificationStep.LEAGUE_PUSHES,
            ),
            log,
        )
        assertEquals(GamificationStep.entries.map { it.ordinal + 1 }, report.counts.values.toList())
        assertEquals("league_assign", GamificationStep.LEAGUE_ASSIGN.key)
        assertEquals("league_close", GamificationStep.LEAGUE_CLOSE.key)
        assertEquals("league_pushes", GamificationStep.LEAGUE_PUSHES.key)
        assertTrue(report.failures.isEmpty())
    }

    @Test
    fun un_paso_que_lanza_no_frena_a_los_siguientes_y_queda_en_failures() = runBlocking {
        val log = mutableListOf<GamificationStep>()
        val report = GamificationCycle(runners(log, failOn = GamificationStep.SPORTSMANSHIP)).runOnce()
        assertEquals(GamificationStep.entries.toList(), log)
        assertEquals(listOf(CycleFailure(GamificationStep.SPORTSMANSHIP, "se cayó sportsmanship")), report.failures)
        assertEquals(0, report.count(GamificationStep.SPORTSMANSHIP))
        assertEquals(GamificationStep.WEEKS.ordinal + 1, report.count(GamificationStep.WEEKS))
    }

    @Test
    fun exclusive_then_run_corre_el_bloque_antes_del_ciclo() = runBlocking {
        val log = mutableListOf<String>()
        val cycle = GamificationCycle(GamificationStep.entries.associateWith { step -> { log += step.key; 0 } })
        val (value, report) = cycle.exclusiveThenRun { log += "shift"; 42 }
        assertEquals(42, value)
        assertEquals("shift", log.first())
        assertEquals(GamificationStep.entries.size + 1, log.size)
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
            leagues = LeagueService(FakeLeagueRepo(), notifier, clock, rules),
        )

        val report = cycle.runOnce()
        assertEquals(1, report.count(GamificationStep.POINTS))
        assertEquals(1, report.count(GamificationStep.BADGES))
        assertEquals(0, report.count(GamificationStep.SPORTSMANSHIP))
        assertEquals(0, report.count(GamificationStep.WEEKS))
        assertEquals(0, report.count(GamificationStep.LEAGUE_ASSIGN))
        assertEquals(0, report.count(GamificationStep.LEAGUE_CLOSE))
        assertEquals(0, report.count(GamificationStep.LEAGUE_PUSHES))
        assertTrue(report.failures.isEmpty())
        assertTrue(BadgeKey.DEBUT.key in badgeRepo.badgesOf(player).map { it.key })

        // Idempotente: una segunda vuelta no hace nada.
        val again = cycle.runOnce()
        assertEquals(0, again.counts.values.sum())
    }

    @Test
    fun el_paso_de_liga_asigna_y_la_segunda_vuelta_no_duplica() = runBlocking {
        val now = LocalDateTime.of(2026, 12, 2, 20, 0)
        val repo = FakeLeagueRepo()
        val player = UUID.randomUUID().also { repo.profiles += it }
        repo.addMatch(PointMatch(4.646, -74.078, now.minusDays(1), "Cancha El Campín"), player)
        val clock = clockAt(now)
        val notifier = GamificationNotifier(FakeStreakRepo(), FakeUsers(emptyMap()), FakeFcm(), clock, GameRules.TESTING)
        val leagues = LeagueService(repo, notifier, clock, GameRules.TESTING)
        val cycle = GamificationCycle(
            GamificationStep.entries.associateWith<GamificationStep, () -> Int> { { 0 } } +
                (GamificationStep.LEAGUE_ASSIGN to leagues::assignDue),
        )

        assertEquals(1, cycle.runOnce().count(GamificationStep.LEAGUE_ASSIGN))
        assertEquals(0, cycle.runOnce().count(GamificationStep.LEAGUE_ASSIGN))
        assertEquals(1, repo.members.size)
    }

    @Test
    fun tras_el_cierre_de_liga_la_semana_nueva_se_asigna_en_la_misma_vuelta_y_otra_vuelta_no_cambia_nada() = runBlocking {
        // Perfil de pruebas: grupos desde 2, sube 1 (en Bronce nadie baja), sin horario silencioso.
        val wednesday = LocalDateTime.of(2026, 12, 2, 20, 0)
        val monday = LocalDateTime.of(2026, 12, 7, 9, 0)
        val repo = FakeLeagueRepo()
        val first = UUID.randomUUID().also { repo.profiles += it }
        val second = UUID.randomUUID().also { repo.profiles += it }
        val campin = PointMatch(4.646, -74.078, wednesday.minusDays(1), "Cancha El Campín")
        repo.addMatch(campin, first, points = 20)
        repo.addMatch(campin, second, points = 10)
        repo.addMatch(campin.copy(at = monday.minusHours(2)), first, second)
        val fcm = FakeFcm()
        val tokens = mapOf(first to "t1", second to "t2")

        fun cycleAt(at: LocalDateTime): GamificationCycle {
            val clock = clockAt(at)
            val notifier = GamificationNotifier(FakeStreakRepo(), FakeUsers(tokens), fcm, clock, GameRules.TESTING)
            val leagues = LeagueService(repo, notifier, clock, GameRules.TESTING)
            return GamificationCycle(
                GamificationStep.entries.associateWith<GamificationStep, () -> Int> { { 0 } } +
                    mapOf(
                        GamificationStep.LEAGUE_CLOSE to leagues::closeDueWeeks,
                        GamificationStep.LEAGUE_ASSIGN to leagues::assignDue,
                        GamificationStep.LEAGUE_PUSHES to leagues::sendResultPushes,
                    ),
            )
        }

        assertEquals(2, cycleAt(wednesday).runOnce().count(GamificationStep.LEAGUE_ASSIGN))

        val report = cycleAt(monday).runOnce()
        assertEquals(1, report.count(GamificationStep.LEAGUE_CLOSE))
        assertEquals(2, report.count(GamificationStep.LEAGUE_ASSIGN))
        assertEquals(1, report.count(GamificationStep.LEAGUE_PUSHES))
        val week = SeasonCalendar.weekStartOf(wednesday)
        val nextWeek = SeasonCalendar.weekStartOf(monday)
        assertEquals(LeagueOutcome.PROMOTED, repo.memberOf(first, week)?.outcome)
        assertEquals(LeagueOutcome.STAYED, repo.memberOf(second, week)?.outcome)
        assertEquals(LeagueDivision.SILVER, repo.leagueOf(first, nextWeek)?.division)
        assertEquals(LeagueDivision.BRONZE, repo.leagueOf(second, nextWeek)?.division)

        val snapshot = repo.members.map { it.copy() }
        val again = cycleAt(monday.plusMinutes(1)).runOnce()
        assertEquals(0, again.counts.values.sum())
        assertEquals(snapshot, repo.members)
        assertEquals(1, fcm.sent.size)
    }
}
