package com.eldraft.backend.service

import com.eldraft.backend.notifications.GamificationNotifier
import com.eldraft.backend.notifications.PushCopy
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StreakServiceTest {

    /** Lanzamiento el lunes 30 de noviembre de 2026; esa semana cierra el 7 de diciembre a las 00:05. */
    private val launch = LocalDateTime.of(2026, 11, 30, 8, 0)
    private val week = LocalDate.of(2026, 11, 30)
    private val closeTime = LocalDateTime.of(2026, 12, 7, 0, 5)
    private val wednesday = LocalDateTime.of(2026, 12, 2, 19, 0)
    private val fridayEvening = LocalDateTime.of(2026, 12, 4, 18, 30)

    private val a = UUID.randomUUID()
    private val b = UUID.randomUUID()
    private val c = UUID.randomUUID()
    private val d = UUID.randomUUID()

    private val streaks = FakeStreakRepo()
    private val points = FakePointsRepo(since = launch)
    private val fcm = FakeFcm()

    private fun service(at: LocalDateTime): StreakService {
        val clock = clockAt(at)
        val notifier = GamificationNotifier(streaks, FakeUsers(streaks.tokens), fcm, clock)
        return StreakService(streaks, points, notifier, clock)
    }

    @Test
    fun cierra_semana_jugada_con_comodin_y_sin_comodin() {
        streaks.profiles[a] = StreakState(2, 2, 1)
        streaks.profiles[b] = StreakState(2, 2, 1)
        streaks.profiles[c] = StreakState(2, 2, 0)
        streaks.scans += FakeStreakScan(a, wednesday)

        assertEquals(1, service(closeTime).closeDueWeeks())

        assertEquals(StreakState(3, 3, 1), streaks.profiles[a])
        assertEquals(StreakState(2, 2, 0), streaks.profiles[b])
        assertEquals(StreakState(0, 2, 0), streaks.profiles[c])
        assertEquals(StreakOutcome.PLAYED, streaks.weeks.getValue(a to week).outcome)
        assertEquals(StreakOutcome.FROZEN, streaks.weeks.getValue(b to week).outcome)
        assertEquals(StreakOutcome.BROKEN, streaks.weeks.getValue(c to week).outcome)
        assertEquals(true, streaks.closures[week])
    }

    @Test
    fun la_semana_no_se_cierra_antes_del_lunes_a_las_00_05() {
        streaks.profiles[a] = StreakState(0, 0, 1)
        streaks.scans += FakeStreakScan(a, wednesday)
        assertEquals(0, service(closeTime.minusMinutes(1)).closeDueWeeks())
        assertTrue(streaks.applied.isEmpty())
    }

    @Test
    fun escaneo_del_domingo_23_59_cuenta_para_la_semana_que_cierra() {
        streaks.profiles[a] = StreakState(0, 0, 1)
        streaks.profiles[b] = StreakState(0, 0, 1)
        streaks.scans += FakeStreakScan(a, LocalDateTime.of(2026, 12, 6, 23, 59))
        streaks.scans += FakeStreakScan(b, LocalDateTime.of(2026, 12, 7, 0, 0))

        service(closeTime).closeDueWeeks()

        assertEquals(StreakState(1, 1, 1), streaks.profiles[a])
        // El lunes 00:00 ya es la semana siguiente.
        assertEquals(StreakState(0, 0, 1), streaks.profiles[b])
        assertEquals(listOf(a to week), streaks.applied)
    }

    @Test
    fun escaneo_de_partido_cancelado_no_cuenta() {
        streaks.profiles[a] = StreakState(1, 1, 0)
        streaks.scans += FakeStreakScan(a, wednesday, cancelled = true)
        service(closeTime).closeDueWeeks()
        assertEquals(StreakState(0, 1, 0), streaks.profiles[a])
    }

    @Test
    fun cerrar_dos_veces_no_duplica() {
        streaks.profiles[a] = StreakState(0, 0, 1)
        streaks.scans += FakeStreakScan(a, wednesday)
        assertEquals(1, service(closeTime).closeDueWeeks())
        assertEquals(0, service(closeTime.plusMinutes(1)).closeDueWeeks())
        assertEquals(listOf(a to week), streaks.applied)
        assertEquals(StreakState(1, 1, 1), streaks.profiles[a])
    }

    @Test
    fun reiniciar_a_mitad_solo_procesa_a_los_que_faltan() {
        streaks.profiles[a] = StreakState(2, 2, 1)
        streaks.profiles[b] = StreakState(2, 2, 1)
        streaks.profiles[c] = StreakState(2, 2, 0)
        streaks.scans += FakeStreakScan(a, wednesday)
        streaks.failOn = b

        assertFailsWith<IllegalStateException> { service(closeTime).closeDueWeeks() }
        assertEquals(listOf(a to week), streaks.applied)
        assertEquals(false, streaks.closures[week])

        assertEquals(1, service(closeTime.plusMinutes(1)).closeDueWeeks())
        assertEquals(listOf(a to week, b to week, c to week), streaks.applied)
        assertEquals(StreakState(3, 3, 1), streaks.profiles[a])
        assertEquals(StreakState(2, 2, 0), streaks.profiles[b])
        assertEquals(StreakState(0, 2, 0), streaks.profiles[c])
        assertEquals(true, streaks.closures[week])
    }

    @Test
    fun tras_una_caida_cierra_las_semanas_pendientes_en_orden() {
        points.since = LocalDateTime.of(2026, 11, 16, 8, 0)
        streaks.profiles[a] = StreakState(0, 0, 1)
        streaks.scans += FakeStreakScan(a, LocalDateTime.of(2026, 11, 18, 19, 0))
        streaks.scans += FakeStreakScan(a, wednesday)

        assertEquals(3, service(closeTime).closeDueWeeks())

        val w1 = LocalDate.of(2026, 11, 16)
        val w2 = LocalDate.of(2026, 11, 23)
        assertEquals(listOf(w1, w2, week), streaks.closures.keys.toList())
        assertEquals(listOf(a to w1, a to w2, a to week), streaks.applied)
        // Jugó, se congeló con el comodín y volvió a jugar: la racha sigue.
        assertEquals(StreakOutcome.FROZEN, streaks.weeks.getValue(a to w2).outcome)
        assertEquals(StreakState(2, 2, 0), streaks.profiles[a])
    }

    @Test
    fun racha_0_sin_jugar_no_gasta_comodin() {
        streaks.evaluateAll = true
        streaks.profiles[a] = StreakState(0, 3, 1)
        service(closeTime).closeDueWeeks()
        assertTrue(streaks.applied.isEmpty())
        assertEquals(StreakState(0, 3, 1), streaks.profiles[a])
        assertEquals(true, streaks.closures[week])
    }

    @Test
    fun aviso_solo_a_racha_mayor_que_0_sin_jugar() {
        streaks.profiles[a] = StreakState(2, 2, 1)
        streaks.profiles[b] = StreakState(0, 0, 1)
        streaks.profiles[c] = StreakState(3, 3, 1)
        streaks.profiles[d] = StreakState(1, 1, 0)
        streaks.scans += FakeStreakScan(c, wednesday)
        streaks.tokens[a] = "token-a"
        streaks.tokens[b] = "token-b"
        streaks.tokens[c] = "token-c"
        // d no tiene token.

        assertEquals(1, service(fridayEvening).sendStreakAtRiskReminders())
        assertEquals(listOf("token-a"), fcm.sent.map { it.first })
        assertEquals("streak_at_risk", fcm.sent.single().third["type"])

        // El mismo día ya no se repite.
        assertEquals(0, service(fridayEvening.plusMinutes(30)).sendStreakAtRiskReminders())
        assertEquals(1, fcm.sent.size)
    }

    @Test
    fun aviso_fuera_de_viernes_18_21_no_sale() {
        streaks.profiles[a] = StreakState(2, 2, 1)
        streaks.tokens[a] = "token-a"
        assertEquals(0, service(LocalDateTime.of(2026, 12, 4, 17, 59)).sendStreakAtRiskReminders())
        assertEquals(0, service(LocalDateTime.of(2026, 12, 4, 21, 0)).sendStreakAtRiskReminders())
        assertEquals(0, service(LocalDateTime.of(2026, 12, 3, 18, 30)).sendStreakAtRiskReminders())
        assertTrue(fcm.sent.isEmpty())
        assertTrue(streaks.pushes.isEmpty())
    }

    // --- perfil de pruebas (GameRules.TESTING) ---

    private fun testing(at: LocalDateTime): StreakService {
        val clock = clockAt(at)
        val notifier = GamificationNotifier(streaks, FakeUsers(streaks.tokens), fcm, clock, GameRules.TESTING)
        return StreakService(streaks, points, notifier, clock, GameRules.TESTING)
    }

    @Test
    fun con_el_perfil_de_pruebas_el_aviso_de_racha_sale_un_martes_a_las_10_y_no_repite_ese_dia() {
        streaks.profiles[a] = StreakState(2, 2, 1)
        streaks.tokens[a] = "token-a"
        val tuesday = LocalDateTime.of(2026, 12, 1, 10, 0)
        assertEquals(1, testing(tuesday).sendStreakAtRiskReminders())
        assertEquals(0, testing(tuesday.plusHours(5)).sendStreakAtRiskReminders())
        assertEquals(1, fcm.sent.size)
        // Al día siguiente vuelve a salir.
        assertEquals(1, testing(tuesday.plusDays(1)).sendStreakAtRiskReminders())
        // En producción, ese martes no sale nada.
        streaks.profiles[b] = StreakState(1, 1, 1)
        streaks.tokens[b] = "token-b"
        assertEquals(0, service(tuesday).sendStreakAtRiskReminders())
    }

    @Test
    fun un_escaneo_anterior_al_lanzamiento_no_cuenta_para_la_primera_semana() {
        streaks.profiles[a] = StreakState(1, 1, 0)
        streaks.scans += FakeStreakScan(a, launch.minusHours(1))
        service(closeTime).closeDueWeeks()
        assertEquals(StreakState(0, 1, 0), streaks.profiles[a])
        assertEquals(StreakOutcome.BROKEN, streaks.weeks.getValue(a to week).outcome)
    }

    @Test
    fun sin_ficha_no_hay_racha_pero_la_semana_se_cierra() {
        streaks.scans += FakeStreakScan(a, wednesday)
        streaks.evaluateAll = true
        assertEquals(1, service(closeTime).closeDueWeeks())
        assertTrue(streaks.applied.isEmpty())
        assertEquals(true, streaks.closures[week])
    }

    @Test
    fun sin_fecha_de_lanzamiento_no_se_cierra_ni_se_avisa() {
        points.since = null
        streaks.profiles[a] = StreakState(2, 2, 1)
        streaks.tokens[a] = "token-a"
        assertEquals(0, service(closeTime).closeDueWeeks())
        assertEquals(0, service(fridayEvening).sendStreakAtRiskReminders())
        assertTrue(streaks.closures.isEmpty())
        assertTrue(fcm.sent.isEmpty())
    }

    @Test
    fun la_semana_que_cruza_el_ano_cuenta_hasta_el_domingo_23_59_y_cierra_el_lunes_de_enero() {
        points.since = LocalDateTime.of(2026, 12, 28, 8, 0)
        streaks.profiles[a] = StreakState(2, 2, 0)
        streaks.profiles[b] = StreakState(2, 2, 0)
        streaks.scans += FakeStreakScan(a, LocalDateTime.of(2027, 1, 3, 23, 59))
        streaks.scans += FakeStreakScan(b, LocalDateTime.of(2027, 1, 4, 0, 0))

        assertEquals(0, service(LocalDateTime.of(2027, 1, 4, 0, 4)).closeDueWeeks())
        assertEquals(1, service(LocalDateTime.of(2027, 1, 4, 0, 5)).closeDueWeeks())

        val newYearWeek = LocalDate.of(2026, 12, 28)
        assertEquals(StreakState(3, 3, 0), streaks.profiles[a])
        assertEquals(StreakState(0, 2, 0), streaks.profiles[b])
        assertEquals(true, streaks.closures[newYearWeek])
    }

    @Test
    fun el_aviso_dice_si_hay_comodin_segun_la_ficha_de_cada_uno() {
        streaks.profiles[a] = StreakState(2, 2, 1)
        streaks.profiles[b] = StreakState(4, 4, 0)
        streaks.tokens[a] = "token-a"
        streaks.tokens[b] = "token-b"

        assertEquals(2, service(fridayEvening).sendStreakAtRiskReminders())
        val titles = fcm.sent.associate { it.first to it.second }
        assertEquals(PushCopy.streakAtRisk(2, hasFreeze = true).title, titles["token-a"])
        assertEquals(PushCopy.streakAtRisk(4, hasFreeze = false).title, titles["token-b"])
    }
}
