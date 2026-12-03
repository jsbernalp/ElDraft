package com.eldraft.backend.service

import com.eldraft.backend.notifications.GamificationNotifier
import com.eldraft.backend.notifications.PushCopy
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * El tope de un aviso de gamificación por usuario y día lo comparten los
 * servicios (racha, insignias...): lo que gasta uno, no lo envía otro.
 */
class GamificationPushCapTest {

    private val launch = LocalDateTime.of(2026, 11, 30, 8, 0)
    private val friday = LocalDateTime.of(2026, 12, 4, 0, 0)
    private val organizer = UUID.randomUUID()
    private val players = List(4) { UUID.randomUUID() }
    private val x = players[0]

    private val points = FakePointsRepo(since = launch)
    private val badgeRepo = FakeBadgeRepo(points)
    private val questRepo = FakeQuestRepo(points)
    private val streaks = FakeStreakRepo()
    private val fcm = FakeFcm()

    private fun notifier(at: LocalDateTime) =
        GamificationNotifier(streaks, FakeUsers(streaks.tokens), fcm, clockAt(at))

    private fun streakService(at: LocalDateTime) = StreakService(streaks, points, notifier(at), clockAt(at))

    private fun badgeService(at: LocalDateTime): BadgeService {
        val clock = clockAt(at)
        return BadgeService(badgeRepo, points, QuestService(questRepo, badgeRepo, points, clock), notifier(at), clock)
    }

    @Test
    fun el_aviso_de_racha_gasta_el_dia_y_la_insignia_del_mismo_dia_se_gana_sin_push() {
        streaks.profiles[x] = StreakState(2, 2, 1)
        players.forEach { streaks.tokens[it] = "token-$it" }

        // 18:30: x no ha jugado esta semana y recibe el aviso de racha.
        assertEquals(1, streakService(friday.withHour(18).withMinute(30)).sendStreakAtRiskReminders())
        assertEquals(1, fcm.sent.size)

        // 19:00: x juega un partido de 4, se liquida y se evalúa a las 19:47.
        val at = friday.withHour(19)
        val id = points.addMatch(organizer, at)
        players.forEach {
            points.scan(id, it, at)
            badgeRepo.postulate(id, it, "Defensa", at.minusDays(1))
        }
        TrustPointsService(points, clockAt(at.plusMinutes(46))).settleDueMatches()
        badgeService(at.plusMinutes(47)).evaluateDue()

        // La insignia queda (la app la celebra al entrar) pero sin segundo push para x.
        assertEquals(setOf("debut"), badgeRepo.badgesOf(x).map { it.key }.toSet())
        assertNull(badgeRepo.badgesOf(x).single().seenAt)
        assertEquals(1, fcm.sent.count { it.first == "token-$x" })
        // Los otros tres sí reciben el suyo: el tope es por usuario.
        players.drop(1).forEach { p -> assertEquals(1, fcm.sent.count { it.first == "token-$p" }) }
        assertEquals(1 + 3, fcm.sent.size)
    }

    @Test
    fun el_aviso_de_racha_no_sale_si_el_usuario_ya_gasto_su_aviso_del_dia() {
        streaks.profiles[x] = StreakState(2, 2, 1)
        streaks.tokens[x] = "token-$x"
        val noon = friday.withHour(18).withMinute(10)
        assertTrue(notifier(noon).trySend(x, "badge_earned", PushCopy.streakAtRisk(1, false)))

        assertEquals(0, streakService(noon.plusMinutes(20)).sendStreakAtRiskReminders())
        assertEquals(1, fcm.sent.size)
    }
}
