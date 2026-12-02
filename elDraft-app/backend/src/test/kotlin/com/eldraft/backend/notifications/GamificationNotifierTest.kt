package com.eldraft.backend.notifications

import com.eldraft.backend.repository.StreakRepository
import com.eldraft.backend.service.FakeFcm
import com.eldraft.backend.service.FakeStreakRepo
import com.eldraft.backend.service.FakeUsers
import com.eldraft.backend.service.GameRules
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

    // --- perfil de pruebas (GameRules.TESTING) ---

    private fun testing(at: LocalDateTime) =
        GamificationNotifier(streaks, FakeUsers(mapOf(user to "token")), fcm, clockAt(at), GameRules.TESTING)

    @Test
    fun con_el_perfil_de_pruebas_sale_a_las_23_y_un_segundo_aviso_del_dia_tambien() {
        assertTrue(testing(LocalDateTime.of(2026, 12, 4, 23, 0)).trySend(user, "streak_at_risk", text))
        assertTrue(testing(LocalDateTime.of(2026, 12, 4, 23, 30)).trySend(user, "badge_earned", text))
        assertEquals(2, fcm.sent.size)
        // La reserva del día se sigue registrando (la primera; el índice es usuario+día).
        assertEquals(setOf(user to LocalDate.of(2026, 12, 4)), streaks.pushes)
    }

    @Test
    fun a_las_20_59_sale_y_a_las_07_59_no() {
        assertTrue(notifier(LocalDateTime.of(2026, 12, 4, 20, 59)).trySend(user, "badge_earned", text))
        val other = UUID.randomUUID()
        assertFalse(
            notifier(LocalDateTime.of(2026, 12, 5, 7, 59), tokens = mapOf(other to "t2")).trySend(other, "badge_earned", text),
        )
        assertEquals(1, fcm.sent.size)
    }

    @Test
    fun el_tope_es_por_usuario_y_no_por_tipo_de_aviso() {
        val other = UUID.randomUUID()
        val n = notifier(LocalDateTime.of(2026, 12, 4, 18, 0), tokens = mapOf(user to "t1", other to "t2"))
        assertTrue(n.trySend(user, "streak_at_risk", text))
        assertFalse(n.trySend(user, "league_result", text))
        assertFalse(n.trySend(user, "badge_earned", text))
        // Otro usuario el mismo día no se ve afectado.
        assertTrue(n.trySend(other, "badge_earned", text))
        assertEquals(listOf("t1", "t2"), fcm.sent.map { it.first })
    }

    @Test
    fun si_fcm_rechaza_el_aviso_devuelve_false_y_el_dia_queda_gastado() {
        val rejecting = object : FcmService(serviceAccountPath = null) {
            override fun sendToToken(token: String?, title: String, body: String, data: Map<String, String>) = false
        }
        val at = LocalDateTime.of(2026, 12, 4, 18, 0)
        val n = GamificationNotifier(streaks, FakeUsers(mapOf(user to "token")), rejecting, clockAt(at))
        assertFalse(n.trySend(user, "streak_at_risk", text))
        // Mejor un aviso perdido que dos seguidos: no se reintenta ese día.
        assertFalse(notifier(at.plusMinutes(30)).trySend(user, "badge_earned", text))
        assertTrue(fcm.sent.isEmpty())
        assertEquals(setOf(user to at.toLocalDate()), streaks.pushes)
    }

    @Test
    fun un_token_en_blanco_no_envia_ni_reserva_el_dia() {
        val at = LocalDateTime.of(2026, 12, 4, 18, 0)
        assertFalse(notifier(at, tokens = mapOf(user to "  ")).trySend(user, "streak_at_risk", text))
        assertTrue(fcm.sent.isEmpty())
        assertTrue(streaks.pushes.isEmpty())
        // Registra el token esa tarde: el aviso del día sigue disponible.
        assertTrue(notifier(at.plusHours(1)).trySend(user, "badge_earned", text))
        assertEquals(1, fcm.sent.size)
    }

    @Test
    fun sin_token_no_reserva_el_dia_y_un_intento_posterior_con_token_sale() {
        val at = LocalDateTime.of(2026, 12, 4, 18, 0)
        assertFalse(notifier(at, tokens = emptyMap()).trySend(user, "badge_earned", text))
        assertTrue(fcm.sent.isEmpty())
        assertTrue(streaks.pushes.isEmpty())
        // Mismo día, ya con token.
        assertTrue(notifier(at.plusHours(2)).trySend(user, "league_result", text))
        assertEquals(1, fcm.sent.size)
        assertEquals(setOf(user to at.toLocalDate()), streaks.pushes)
    }
}
