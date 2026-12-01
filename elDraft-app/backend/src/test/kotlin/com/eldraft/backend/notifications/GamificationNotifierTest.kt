package com.eldraft.backend.notifications

import com.eldraft.backend.repository.StreakRepository
import com.eldraft.backend.service.FakeFcm
import com.eldraft.backend.service.FakeStreakRepo
import com.eldraft.backend.service.FakeUsers
import com.eldraft.backend.service.clockAt
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GamificationNotifierTest {

    private val user = UUID.randomUUID()
    private val text = PushCopy.streakAtRisk(3, hasFreeze = true)
    private val streaks = FakeStreakRepo()
    private val fcm = FakeFcm()

    private fun notifier(
        at: LocalDateTime,
        tokens: Map<UUID, String> = mapOf(user to "token"),
        repo: StreakRepository = streaks,
    ) = GamificationNotifier(repo, FakeUsers(tokens), fcm, clockAt(at))

    @Test
    fun segundo_aviso_del_mismo_dia_no_sale() {
        assertTrue(notifier(LocalDateTime.of(2026, 12, 4, 18, 0)).trySend(user, "streak_at_risk", text))
        assertFalse(notifier(LocalDateTime.of(2026, 12, 4, 20, 0)).trySend(user, "badge_earned", text))
        assertEquals(1, fcm.sent.size)
        // Al día siguiente sí.
        assertTrue(notifier(LocalDateTime.of(2026, 12, 5, 9, 0)).trySend(user, "streak_at_risk", text))
    }

    @Test
    fun a_las_21_00_no_sale() {
        assertFalse(notifier(LocalDateTime.of(2026, 12, 4, 21, 0)).trySend(user, "streak_at_risk", text))
        assertFalse(notifier(LocalDateTime.of(2026, 12, 5, 7, 59)).trySend(user, "streak_at_risk", text))
        assertTrue(fcm.sent.isEmpty())
        // El horario silencioso no gasta el aviso del día.
        assertTrue(streaks.pushes.isEmpty())
        assertTrue(notifier(LocalDateTime.of(2026, 12, 5, 8, 0)).trySend(user, "streak_at_risk", text))
    }

    @Test
    fun sin_token_no_lanza() {
        assertFalse(notifier(LocalDateTime.of(2026, 12, 4, 18, 0), tokens = emptyMap()).trySend(user, "streak_at_risk", text))
        assertTrue(fcm.sent.isEmpty())

        // Ni aunque falle la base de datos.
        val broken = object : StreakRepository() {
            override fun tryReservePush(userId: UUID, day: LocalDate, kind: String, now: LocalDateTime): Boolean =
                error("sin conexión")
        }
        assertFalse(notifier(LocalDateTime.of(2026, 12, 4, 18, 0), repo = broken).trySend(user, "streak_at_risk", text))
    }

    @Test
    fun el_push_lleva_el_tipo_para_que_el_cliente_lo_decore() {
        notifier(LocalDateTime.of(2026, 12, 4, 18, 0)).trySend(user, "streak_at_risk", text, mapOf("type" to "otro"))
        assertEquals("streak_at_risk", fcm.sent.single().third["type"])
        assertEquals(text.title, fcm.sent.single().second)
    }
}
