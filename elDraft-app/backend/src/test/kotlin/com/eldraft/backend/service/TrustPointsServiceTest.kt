package com.eldraft.backend.service

import com.eldraft.backend.repository.RaterScore
import com.eldraft.backend.repository.RatingsReceived
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrustPointsServiceTest {

    /** Lanzamiento: lunes 30 de noviembre de 2026, 08:00. */
    private val launch = LocalDateTime.of(2026, 11, 30, 8, 0)
    private val start = LocalDateTime.of(2026, 12, 2, 19, 0)
    private val organizer = UUID.randomUUID()
    private val players = List(6) { UUID.randomUUID() }
    private val repo = FakePointsRepo(since = launch)

    private fun service(at: LocalDateTime) = TrustPointsService(repo, clockAt(at))

    /** Partido con [count] jugadores (sin el organizador) que escanearon a la hora. */
    private fun matchWith(count: Int, at: LocalDateTime = start, org: UUID = organizer, status: String = "active"): UUID {
        val id = repo.addMatch(org, at, status)
        players.take(count).forEach { repo.scan(id, it, at) }
        return id
    }

    @Test
    fun liquida_a_los_46_min_y_no_a_los_45_59() {
        val id = matchWith(4)
        assertEquals(0, service(start.plusMinutes(45)).settleDueMatches())
        assertEquals(0, service(start.plusMinutes(45).plusSeconds(59)).settleDueMatches())
        assertTrue(repo.rows.isEmpty())
        assertEquals(1, service(start.plusMinutes(46)).settleDueMatches())
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), repo.pointsOf(id, players[0]))
    }

    @Test
    fun el_escaneo_del_ultimo_instante_entra_en_la_liquidacion() {
        // Tres a la hora y el 4.º escanea a +44:59 (dentro de la ventana) y su
        // commit llega a +45:00.05: con el margen de gracia, cuenta.
        val id = matchWith(3)
        assertEquals(0, service(start.plusMinutes(45)).settleDueMatches())
        repo.scan(id, players[3], start.plusMinutes(44).plusSeconds(59))
        assertEquals(1, service(start.plusMinutes(46)).settleDueMatches())
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), repo.pointsOf(id, players[3]))
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), repo.pointsOf(id, players[0]))
        val view = service(start.plusMinutes(50)).matchPoints(id, players[3])
        assertEquals(MatchPointsStatus.AWARDED, view?.status)
    }

    @Test
    fun no_liquida_partidos_anteriores_al_lanzamiento() {
        val old = matchWith(4, at = launch.minusDays(1))
        assertEquals(0, service(start.plusHours(2)).settleDueMatches())
        assertTrue(repo.rows.isEmpty())
        assertNull(repo.matches.getValue(old).pointsSettledAt)
        assertNull(service(start.plusHours(2)).matchPoints(old, players[0]))
    }

    @Test
    fun liquidar_dos_veces_no_duplica() {
        matchWith(4)
        val svc = service(start.plusHours(1))
        assertEquals(1, svc.settleDueMatches())
        val after = repo.rows.toList()
        assertEquals(0, svc.settleDueMatches())
        assertEquals(after, repo.rows)
        assertEquals(4, repo.rows.size)
    }

    @Test
    fun liquida_en_orden_y_el_tope_toma_los_dos_primeros_del_dia() {
        // Tres partidos el mismo día para players[0], creados en orden inverso.
        val late = matchWith(4, at = start.plusHours(3))
        val middle = matchWith(4, at = start.plusHours(1))
        val early = matchWith(4, at = start.minusHours(1))
        // Se pone al día de un golpe (p. ej. tras una caída).
        assertEquals(3, service(start.plusHours(5)).settleDueMatches())
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), repo.pointsOf(early, players[0]))
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), repo.pointsOf(middle, players[0]))
        assertTrue(repo.pointsOf(late, players[0]).isEmpty())
    }

    @Test
    fun deportividad_solo_con_puntos_base_en_ese_partido() {
        val first = matchWith(4, at = start.minusHours(2))
        val second = matchWith(4, at = start)
        val third = matchWith(4, at = start.plusHours(2)) // topado para players[0..3]
        listOf(first, third).forEach { id ->
            repo.rate(id, players[0], 5)
            repo.rate(id, players[0], 5)
        }
        service(start.plusHours(4)).settleDueMatches()
        assertEquals(3, service(start.plusHours(27)).settleDueSportsmanship())
        assertEquals(10, repo.pointsOf(first, players[0])[PointReason.SPORTSMANSHIP])
        assertNull(repo.pointsOf(second, players[0])[PointReason.SPORTSMANSHIP])
        // Sin puntos base en el tercero: el compañerismo no abre un tercer partido.
        assertTrue(repo.pointsOf(third, players[0]).isEmpty())
    }

    @Test
    fun deportividad_se_liquida_a_las_24_h() {
        val id = matchWith(4)
        repo.rate(id, players[1], 4)
        repo.rate(id, players[1], 5)
        service(start.plusHours(1)).settleDueMatches()
        assertEquals(0, service(start.plusHours(24).minusMinutes(1)).settleDueSportsmanship())
        assertEquals(1, service(start.plusHours(24)).settleDueSportsmanship())
        assertEquals(10, repo.pointsOf(id, players[1])[PointReason.SPORTSMANSHIP])
        // Una sola nota no alcanza.
        assertNull(repo.pointsOf(id, players[2])[PointReason.SPORTSMANSHIP])
        // Notas posteriores no cambian nada.
        repo.rate(id, players[2], 5)
        repo.rate(id, players[2], 5)
        assertEquals(0, service(start.plusHours(30)).settleDueSportsmanship())
        assertNull(repo.pointsOf(id, players[2])[PointReason.SPORTSMANSHIP])
    }

    @Test
    fun el_compañerismo_guarda_la_foto_del_promedio_y_las_filas_base_no() {
        val id = matchWith(4)
        repo.rate(id, players[0], 5)
        repo.rate(id, players[0], 4)
        repo.rate(id, players[1], 4)
        repo.rate(id, players[1], 4)
        service(start.plusHours(1)).settleDueMatches()
        service(start.plusHours(24)).settleDueSportsmanship()
        fun row(player: UUID, reason: PointReason) =
            repo.rows.single { it.first == id && it.second.playerId == player && it.second.reason == reason }.second
        assertEquals(4.5, row(players[0], PointReason.SPORTSMANSHIP).score)
        assertEquals(4.0, row(players[1], PointReason.SPORTSMANSHIP).score)
        assertNull(row(players[0], PointReason.ATTENDANCE).score)
    }

    @Test
    fun dos_filas_del_mismo_calificador_no_cumplen_el_minimo_de_2() {
        val id = matchWith(4)
        val sameRater = players[1]
        // Doble envío de players[1] a players[0]: dos filas, un solo calificador.
        repo.rate(id, players[0], 5, rater = sameRater)
        repo.rate(id, players[0], 5, rater = sameRater)
        // A players[2] lo califican dos personas distintas.
        repo.rate(id, players[2], 5, rater = players[0])
        repo.rate(id, players[2], 4, rater = players[3])
        service(start.plusHours(1)).settleDueMatches()
        service(start.plusHours(25)).settleDueSportsmanship()
        assertNull(repo.pointsOf(id, players[0])[PointReason.SPORTSMANSHIP])
        assertEquals(10, repo.pointsOf(id, players[2])[PointReason.SPORTSMANSHIP])
    }

    @Test
    fun una_nota_por_calificador_la_primera_en_llegar() {
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        // a manda 5 y luego 1 (doble envío); b manda 4. Cuenta 5 y 4: promedio 4,5.
        val r = RatingsReceived.firstPerRater(listOf(RaterScore(a, 5), RaterScore(b, 4), RaterScore(a, 1)))
        assertEquals(RatingsReceived(average = 4.5, count = 2), r)
        assertEquals(RatingsReceived(average = 0.0, count = 0), RatingsReceived.firstPerRater(emptyList()))
    }

    @Test
    fun vista_pendiente_proyecta_20_mas_10_y_van_N_de_4() {
        val id = repo.addMatch(organizer, start)
        repo.scan(id, players[0], start.minusMinutes(20))
        repo.scan(id, players[1], start.plusMinutes(2))
        val view = assertNotNull(service(start.plusMinutes(5)).matchPoints(id, players[0]))
        assertEquals(MatchPointsStatus.PENDING, view.status)
        assertEquals(listOf(MatchPointLine("attendance", 20), MatchPointLine("early_arrival", 10)), view.lines)
        assertEquals(2, view.validatedCount)
        assertEquals(4, view.minAttendees)

        // El organizador ve en juego sus +15.
        repo.scan(id, organizer, start.minusMinutes(30))
        val org = assertNotNull(service(start.plusMinutes(5)).matchPoints(id, organizer))
        assertEquals(listOf(MatchPointLine("organized", 15)), org.lines)
        assertEquals(3, org.validatedCount)
    }

    @Test
    fun vista_liquidada_con_3_dice_not_enough_players() {
        val id = matchWith(3)
        service(start.plusHours(1)).settleDueMatches()
        val view = assertNotNull(service(start.plusHours(1)).matchPoints(id, players[0]))
        assertEquals(MatchPointsStatus.NOT_ENOUGH_PLAYERS, view.status)
        assertTrue(view.lines.isEmpty())
        assertEquals(3, view.validatedCount)
    }

    @Test
    fun vista_topada_dice_daily_cap() {
        matchWith(4, at = start.minusHours(2))
        matchWith(4, at = start)
        val third = matchWith(4, at = start.plusHours(2))
        service(start.plusHours(4)).settleDueMatches()
        val view = assertNotNull(service(start.plusHours(4)).matchPoints(third, players[0]))
        assertEquals(MatchPointsStatus.DAILY_CAP, view.status)
        assertEquals(4, view.validatedCount)

        val awarded = assertNotNull(service(start.plusHours(4)).matchPoints(repo.matches.keys.first(), players[0]))
        assertEquals(MatchPointsStatus.AWARDED, awarded.status)
        assertEquals(listOf(MatchPointLine("attendance", 20)), awarded.lines)
    }

    @Test
    fun vista_de_cancelado() {
        val id = matchWith(5, status = "cancelled")
        val pending = assertNotNull(service(start.plusMinutes(5)).matchPoints(id, players[0]))
        assertEquals(MatchPointsStatus.CANCELLED, pending.status)
        service(start.plusHours(1)).settleDueMatches()
        assertTrue(repo.rows.isEmpty())
        val settled = assertNotNull(service(start.plusHours(1)).matchPoints(id, players[0]))
        assertEquals(MatchPointsStatus.CANCELLED, settled.status)
        assertTrue(settled.lines.isEmpty())
    }

    // --- perfil de pruebas (GameRules.TESTING) ---

    private fun testing(at: LocalDateTime) = TrustPointsService(repo, clockAt(at), GameRules.TESTING)

    @Test
    fun con_el_perfil_de_pruebas_un_solo_asistente_da_puntos_y_se_ve_van_1_de_1() {
        val id = matchWith(1)
        assertEquals(1, testing(start.plusMinutes(6)).settleDueMatches())
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), repo.pointsOf(id, players[0]))
        val view = testing(start.plusMinutes(7)).matchPoints(id, players[0])
        assertEquals(MatchPointsStatus.AWARDED, view?.status)
        assertEquals(1, view?.minAttendees)
        assertEquals(1, view?.validatedCount)
    }

    @Test
    fun con_el_perfil_de_pruebas_liquida_a_las_5_30_y_no_antes() {
        val id = matchWith(1)
        assertEquals(0, testing(start.plusMinutes(5).plusSeconds(29)).settleDueMatches())
        assertTrue(repo.rows.isEmpty())
        assertEquals(1, testing(start.plusMinutes(5).plusSeconds(30)).settleDueMatches())
        assertEquals(mapOf(PointReason.ATTENDANCE to 20), repo.pointsOf(id, players[0]))
    }

    @Test
    fun con_el_perfil_de_pruebas_un_tercer_partido_del_dia_no_queda_topado() {
        val ids = listOf(start.minusHours(2), start.minusHours(1), start).map { matchWith(1, at = it) }
        assertEquals(3, testing(start.plusHours(1)).settleDueMatches())
        ids.forEach { assertEquals(mapOf(PointReason.ATTENDANCE to 20), repo.pointsOf(it, players[0])) }
        assertEquals(MatchPointsStatus.AWARDED, testing(start.plusHours(1)).matchPoints(ids.last(), players[0])?.status)
    }

    @Test
    fun con_el_perfil_de_pruebas_el_companerismo_sale_a_los_15_min_con_una_calificacion() {
        val id = matchWith(1)
        assertEquals(1, testing(start.plusMinutes(6)).settleDueMatches())
        repo.rate(id, players[0], 5)
        assertEquals(0, testing(start.plusMinutes(14).plusSeconds(59)).settleDueSportsmanship())
        assertEquals(1, testing(start.plusMinutes(15)).settleDueSportsmanship())
        assertEquals(10, repo.pointsOf(id, players[0])[PointReason.SPORTSMANSHIP])
    }

    @Test
    fun en_produccion_la_vista_sigue_diciendo_van_n_de_4() {
        val id = matchWith(2)
        assertEquals(4, service(start.plusMinutes(10)).matchPoints(id, players[0])?.minAttendees)
    }
}
