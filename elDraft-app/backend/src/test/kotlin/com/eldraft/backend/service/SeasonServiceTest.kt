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

class SeasonServiceTest {

    /** Miércoles 2 de diciembre de 2026, 19:30: semana del 30 de noviembre (ISO 49). */
    private val now = LocalDateTime.of(2026, 12, 2, 19, 30)
    private val thisWeek = LocalDate.of(2026, 11, 30)
    private val lastWeek = LocalDate.of(2026, 11, 23)
    /** Lanzamiento el miércoles 18 de noviembre: semana del 16. */
    private val launch = LocalDateTime.of(2026, 11, 18, 8, 0)

    private val user = UUID.randomUUID()
    private val other = UUID.randomUUID()
    private val points = FakePointsRepo(since = launch)
    private val streaks = FakeStreakRepo()
    private val badgeRepo = FakeBadgeRepo(points)
    private val questRepo = FakeQuestRepo(points)
    private val cardRepo = FakeCardRepository()
    private val leagueRepo = FakeLeagueRepo()

    init {
        // Un miércoles, las semanas anteriores ya están cerradas.
        streaks.closures[LocalDate.of(2026, 11, 16)] = true
        streaks.closures[lastWeek] = true
    }

    private fun service(at: LocalDateTime = now): SeasonService {
        val clock = clockAt(at)
        val quests = QuestService(questRepo, badgeRepo, points, clock)
        val notifier = GamificationNotifier(streaks, FakeUsers(emptyMap()), FakeFcm(), clock)
        val badges = BadgeService(badgeRepo, points, quests, notifier, clock)
        val cards = CardService(cardRepo, badgeRepo, points, GameRules.PRODUCTION, clock)
        val league = LeagueService(leagueRepo, notifier, clock)
        return SeasonService(points, streaks, TrustPointsService(points, clock), quests, badges, cards, league, clock)
    }

    private fun closeWeeks(at: LocalDateTime): Int {
        val clock = clockAt(at)
        val notifier = GamificationNotifier(streaks, FakeUsers(emptyMap()), FakeFcm(), clock)
        return StreakService(streaks, points, notifier, clock).closeDueWeeks()
    }

    /** Lunes 30 de noviembre a las 00:03: la semana del 23 terminó pero su cierre (00:05) no ha corrido. */
    private val mondayBeforeClose = LocalDateTime.of(2026, 11, 30, 0, 3)

    @Test
    fun lunes_00_03_con_la_semana_pasada_jugada_y_sin_cerrar_da_la_misma_racha_que_tras_el_cierre() {
        streaks.closures.remove(lastWeek)
        streaks.profiles[user] = StreakState(3, 3, 0)
        streaks.scans += FakeStreakScan(user, LocalDateTime.of(2026, 11, 25, 19, 0))

        val before = service(mondayBeforeClose).season(user)
        // Jugó la semana pasada: cuenta como si ya estuviera cerrada (y es la 4.ª: gana comodín).
        assertEquals(StreakState(3, 3, 0), streaks.profiles[user], "proyectar no escribe nada")
        assertTrue(streaks.applied.isEmpty())
        assertEquals(4, before.streak.current)
        assertEquals(4, before.streak.best)
        assertEquals(1, before.streak.freezes)
        assertFalse(before.streak.thisWeekPlayed)
        assertEquals(WeekMark.PLAYED, before.weeks[6].mark)
        val summaryBefore = assertNotNull(service(mondayBeforeClose).summaryExtras(UUID.randomUUID(), user).streak)
        assertEquals(before.streak, summaryBefore)

        assertEquals(1, closeWeeks(LocalDateTime.of(2026, 11, 30, 0, 5)))

        val after = service(LocalDateTime.of(2026, 11, 30, 0, 6)).season(user)
        // Tras el cierre la misma racha: no se cuenta dos veces.
        assertEquals(before.streak, after.streak)
        assertEquals(before.weeks, after.weeks)
        assertEquals(after.streak, service(LocalDateTime.of(2026, 11, 30, 0, 6)).summaryExtras(UUID.randomUUID(), user).streak)
    }

    @Test
    fun lunes_sin_cerrar_sin_jugar_proyecta_el_comodin_o_la_ruptura() {
        streaks.closures.remove(lastWeek)
        streaks.profiles[user] = StreakState(2, 5, 1)
        streaks.profiles[other] = StreakState(2, 5, 0)

        val frozen = service(mondayBeforeClose).season(user)
        assertEquals(SeasonStreakView(2, 5, 0, 2, 4, false), frozen.streak)
        assertEquals(WeekMark.FROZEN, frozen.weeks[6].mark)
        val broken = service(mondayBeforeClose).season(other)
        assertEquals(0, broken.streak.current)
        assertEquals(WeekMark.MISSED, broken.weeks[6].mark)

        closeWeeks(LocalDateTime.of(2026, 11, 30, 0, 5))
        assertEquals(frozen.streak, service(LocalDateTime.of(2026, 11, 30, 0, 6)).season(user).streak)
        assertEquals(broken.streak, service(LocalDateTime.of(2026, 11, 30, 0, 6)).season(other).streak)
    }

    @Test
    fun sin_ficha_no_se_proyecta_la_semana_sin_cerrar() {
        // El cierre no evalúa a quien no tiene ficha: proyectarle una racha la
        // haría aparecer el lunes a las 00:03 y desaparecer a las 00:05.
        streaks.closures.remove(lastWeek)
        streaks.scans += FakeStreakScan(user, LocalDateTime.of(2026, 11, 25, 19, 0))
        val season = service(mondayBeforeClose).season(user)
        assertEquals(0, season.streak.current)
        assertEquals(WeekMark.PLAYED, season.weeks[6].mark)
    }

    @Test
    fun sin_ficha_devuelve_racha_0_y_1_comodin() {
        val season = service().season(user)
        assertEquals(SeasonStreakView(0, 0, 1, maxFreezes = 2, weeksPerFreeze = 4, thisWeekPlayed = false), season.streak)
        assertEquals(0, season.totalPoints)
        assertEquals(thisWeek, season.weekStart)
        assertEquals(LocalDate.of(2026, 12, 6), season.weekEnd)
        assertEquals(LocalDate.of(2026, 12, 2), season.today)
        assertEquals(49, season.isoWeek)
    }

    @Test
    fun semana_jugada_marca_thisWeekPlayed() {
        streaks.profiles[user] = StreakState(2, 2, 1)
        streaks.profiles[other] = StreakState(2, 2, 1)
        streaks.scans += FakeStreakScan(user, LocalDateTime.of(2026, 11, 30, 10, 0))
        streaks.scans += FakeStreakScan(other, LocalDateTime.of(2026, 11, 29, 23, 59))

        val mine = service().season(user).streak
        assertTrue(mine.thisWeekPlayed)
        assertEquals(2, mine.current)
        assertFalse(service().season(other).streak.thisWeekPlayed)
    }

    @Test
    fun franja_de_8_semanas_con_la_actual_al_final_y_none_antes_del_lanzamiento() {
        streaks.profiles[user] = StreakState(1, 1, 0)
        streaks.weeks[user to LocalDate.of(2026, 11, 16)] =
            StreakStep(StreakOutcome.PLAYED, StreakState(1, 1, 1))
        streaks.weeks[user to lastWeek] = StreakStep(StreakOutcome.FROZEN, StreakState(1, 1, 0))

        val weeks = service().season(user).weeks
        assertEquals(8, weeks.size)
        assertEquals(LocalDate.of(2026, 10, 12), weeks.first().weekStart)
        assertEquals(thisWeek, weeks.last().weekStart)
        assertEquals(
            List(5) { WeekMark.NONE } + listOf(WeekMark.PLAYED, WeekMark.FROZEN, WeekMark.CURRENT),
            weeks.map { it.mark },
        )
        assertEquals(49, weeks.last().isoWeek)
    }

    @Test
    fun semana_sin_cerrar_se_decide_por_la_asistencia() {
        // Sin fila en streak_weeks (racha en 0, o el cierre aún no corre).
        streaks.scans += FakeStreakScan(user, LocalDateTime.of(2026, 11, 25, 19, 0))
        val weeks = service().season(user).weeks
        assertEquals(WeekMark.MISSED, weeks[5].mark)
        assertEquals(WeekMark.PLAYED, weeks[6].mark)
    }

    @Test
    fun puntos_de_la_semana_por_fecha_de_otorgamiento() {
        val sundayMatch = UUID.randomUUID()
        val oldMatch = UUID.randomUUID()
        // Partido del domingo liquidado el lunes 00:10: cuenta en la semana nueva.
        points.rows += sundayMatch to PointRow(
            user, PointReason.ATTENDANCE, 20, LocalDate.of(2026, 11, 29), thisWeek, LocalDateTime.of(2026, 11, 30, 0, 10),
        )
        points.rows += oldMatch to PointRow(
            user, PointReason.ATTENDANCE, 20, LocalDate.of(2026, 11, 25), lastWeek, LocalDateTime.of(2026, 11, 25, 19, 45),
        )
        points.rows += oldMatch to PointRow(
            user, PointReason.EARLY_ARRIVAL, 10, LocalDate.of(2026, 11, 25), lastWeek, LocalDateTime.of(2026, 11, 25, 19, 45),
        )
        // Hoy escaneó antes de la hora y el partido aún no se liquida: +30 en juego.
        val today = points.addMatch(other, LocalDateTime.of(2026, 12, 2, 19, 0))
        points.scan(today, user, LocalDateTime.of(2026, 12, 2, 18, 50))

        val season = service().season(user)
        assertEquals(50, season.totalPoints)
        assertEquals(20, season.weekPoints)
        assertEquals(30, season.pendingPoints)
        assertEquals(sundayMatch, season.recentPoints.first().convocatoryId)
        assertEquals(3, season.recentPoints.size)
    }

    @Test
    fun resumen_sin_liquidar_trae_pending_y_sin_ficha_no_trae_racha() {
        val match = points.addMatch(other, LocalDateTime.of(2026, 12, 2, 19, 0))
        points.scan(match, user, LocalDateTime.of(2026, 12, 2, 19, 5))

        val noProfile = service().summaryExtras(match, user)
        assertEquals(MatchPointsStatus.PENDING, assertNotNull(noProfile.points).status)
        assertEquals(listOf(MatchPointLine("attendance", 20)), noProfile.points!!.lines)
        assertNull(noProfile.streak)

        streaks.profiles[user] = StreakState(3, 4, 1)
        streaks.scans += FakeStreakScan(user, LocalDateTime.of(2026, 12, 2, 19, 5))
        val withProfile = assertNotNull(service().summaryExtras(match, user).streak)
        assertEquals(3, withProfile.current)
        assertTrue(withProfile.thisWeekPlayed)
    }

    @Test
    fun retos_de_la_semana_deterministas_y_sin_escribir() {
        val first = service().season(user)
        val again = service(now.plusHours(3)).season(user)
        assertEquals(QuestRules.assign(user, thisWeek).map { it.key }, first.quests.map { it.key })
        assertEquals(listOf(QuestTier.EASY, QuestTier.MEDIUM, QuestTier.HARD), first.quests.map { it.tier })
        assertEquals(listOf(5, 10, 15), first.quests.map { it.points })
        assertTrue(first.quests.all { it.progress == 0 && it.completedAt == null })
        assertEquals(first.quests, again.quests)
        assertTrue(questRepo.rows.isEmpty(), "leer la temporada no guarda la asignación")
    }

    @Test
    fun insignias_ganadas_y_las_no_vistas_la_mas_antigua_primero() {
        badgeRepo.badges += FakeBadge(user, "debut", null, now.minusDays(1), seenAt = now.minusHours(20))
        badgeRepo.badges += FakeBadge(user, "puntual", null, now.minusHours(2))
        badgeRepo.badges += FakeBadge(user, "salvavidas", null, now.minusHours(3))
        badgeRepo.badges += FakeBadge(other, "muro", null, now)
        // Una clave que este backend no conoce (catálogo futuro) no cuenta ni se celebra.
        badgeRepo.badges += FakeBadge(user, "clave_del_futuro", null, now)

        val season = service().season(user)
        assertEquals(3, season.badges.earned)
        assertEquals(9, season.badges.total)
        assertEquals(listOf(BadgeKey.SALVAVIDAS, BadgeKey.PUNTUAL), season.badges.unseen)
        assertEquals(0, service().season(UUID.randomUUID()).badges.earned)
    }

    @Test
    fun si_insignias_y_retos_fallan_la_temporada_sale_igual_con_racha_y_puntos() {
        streaks.profiles[user] = StreakState(2, 4, 1)
        streaks.scans += FakeStreakScan(user, LocalDateTime.of(2026, 11, 30, 10, 0))
        badgeRepo.broken = true

        val season = service().season(user)
        assertEquals(2, season.streak.current)
        assertEquals(4, season.streak.best)
        assertTrue(season.streak.thisWeekPlayed)
        assertEquals(8, season.weeks.size)
        assertTrue(season.quests.isEmpty())
        assertEquals(SeasonBadges(earned = 0, total = 9, unseen = emptyList()), season.badges)
    }

    // --- Disciplina (capa 3c) ---

    @Test
    fun la_temporada_trae_las_tarjetas_activas_con_su_avance_la_mas_antigua_primero() {
        val d0 = launch.plusDays(1)
        val red = cardRepo.seed(user, CardReason.NO_SHOW, countsFrom = d0)
        val yellow = cardRepo.seed(user, CardReason.LATE_WITHDRAW, countsFrom = d0.plusDays(1), seenAt = d0.plusDays(1))
        cardRepo.seed(user, CardReason.LATE_CANCEL, countsFrom = d0, revokedAt = d0.plusHours(1))
        cardRepo.seed(other, CardReason.NO_SHOW, countsFrom = d0)
        val id = points.addMatch(organizerId = other, scheduledAt = d0.plusDays(2))
        points.scan(id, user, d0.plusDays(2))
        points.rows += id to PointRow(user, PointReason.ATTENDANCE, 20, d0.plusDays(2).toLocalDate(), d0.plusDays(2).toLocalDate(), d0.plusDays(2))

        val cards = assertNotNull(service().season(user).discipline).cards

        assertEquals(listOf(red.id, yellow.id), cards.map { it.card.id })
        assertEquals(1, cards[0].progress)
        assertEquals(4, cards[0].goal)
        assertEquals(0, cards[1].progress)
        assertEquals(2, cards[1].goal)
        assertNull(cards[0].card.seenAt)
        assertNotNull(cards[1].card.seenAt)
    }

    @Test
    fun sin_tarjetas_la_disciplina_viaja_con_la_lista_vacia() {
        val discipline = assertNotNull(service().season(user).discipline)
        assertTrue(discipline.cards.isEmpty())
    }

    @Test
    fun si_fallan_las_tarjetas_la_temporada_sale_con_disciplina_null() {
        cardRepo.broken = true
        val season = service().season(user)
        assertNull(season.discipline)
        assertEquals(SeasonService.WEEKS_SHOWN, season.weeks.size)
    }

    @Test
    fun la_temporada_trae_el_resumen_de_la_liga() {
        val league = assertNotNull(service().season(user).league)
        assertEquals(LeagueStatus.NOT_JOINED, league.status)
        assertEquals(LeagueDivision.BRONZE, league.division)
        assertNull(league.rank)
    }

    @Test
    fun si_falla_la_liga_la_temporada_sale_con_league_null() {
        leagueRepo.broken = true
        val season = service().season(user)
        assertNull(season.league)
        assertEquals(SeasonService.WEEKS_SHOWN, season.weeks.size)
    }
}
