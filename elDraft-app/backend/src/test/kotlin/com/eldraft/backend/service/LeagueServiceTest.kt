package com.eldraft.backend.service

import com.eldraft.backend.notifications.GamificationNotifier
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeagueServiceTest {

    // Miércoles 2 de diciembre de 2026: la semana empieza el lunes 30 de noviembre.
    private val now = LocalDateTime.of(2026, 12, 2, 20, 0)
    private val week = LocalDate.of(2026, 11, 30)
    private val played = LocalDateTime.of(2026, 12, 1, 19, 0)

    // Estadio La Independencia (Tunja): celda 123:-1630, con centro dentro del área piloto.
    private fun campin(at: LocalDateTime = played) = PointMatch(5.5523, -73.3489, at, "Estadio La Independencia, Tunja")

    // El cierre de esa semana: lunes 7 de diciembre a las 00:05.
    private val closeAt = SeasonCalendar.closeDueAt(week)
    private val nextWeek = week.plusWeeks(1)

    // Avisos: cada jugador tiene token; la reserva diaria es la del fake de racha.
    private val tokens = mutableMapOf<UUID, String>()
    private val fcm = FakeFcm()
    private val pushDays = FakeStreakRepo()

    private fun service(repo: FakeLeagueRepo, rules: GameRules = GameRules.TESTING, at: LocalDateTime = now): LeagueService {
        val clock = clockAt(at)
        return LeagueService(repo, GamificationNotifier(pushDays, FakeUsers(tokens), fcm, clock, rules), clock, rules)
    }

    private fun FakeLeagueRepo.player(): UUID =
        UUID.randomUUID().also {
            profiles += it
            tokens[it] = "token-$it"
        }

    /**
     * Jugadores que vienen de Plata y esta semana suman [points] (en ese orden,
     * con un minuto de diferencia), ya asignados a su grupo del Estadio La Independencia.
     */
    private fun FakeLeagueRepo.silverPlayers(points: List<Int>, rules: GameRules = GameRules.PRODUCTION): List<UUID> {
        val players = points.mapIndexed { i, pts ->
            player().also { p ->
                closedWeek(p, week.minusWeeks(1), LeagueDivision.SILVER)
                addMatch(campin(played.plusMinutes(i.toLong())), p, points = pts)
            }
        }
        assertEquals(players.size, service(this, rules).assignDue())
        return players
    }

    private fun pushesTo(player: UUID) = fcm.sent.filter { it.first == tokens.getValue(player) }

    @Test
    fun el_primer_punto_de_la_semana_lo_mete_en_un_grupo_de_su_zona_en_bronce() {
        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.addMatch(campin(), p)

        assertEquals(1, service(repo).assignDue())

        val league = assertNotNull(repo.leagueOf(p, week))
        assertEquals(LeagueRules.cellOf(5.5523, -73.3489), league.zoneKey)
        assertEquals("Estadio La Independencia", league.zoneName)
        assertEquals(LeagueDivision.BRONZE, league.division)
        assertEquals(1, league.number)
    }

    @Test
    fun la_zona_es_la_celda_mas_repetida_de_la_ventana() {
        val repo = FakeLeagueRepo()
        val p = repo.player()
        val norte = PointMatch(5.59, -73.36, played.minusWeeks(2), "Parque Norte, Tunja")
        repo.addMatch(campin(), p)
        repo.addMatch(norte, p)
        repo.addMatch(norte.copy(at = played.minusWeeks(3)), p)

        service(repo).assignDue()

        assertEquals(LeagueRules.cellOf(5.59, -73.36), repo.leagueOf(p, week)?.zoneKey)
    }

    @Test
    fun el_jugador_21_abre_el_grupo_2_de_la_zona() {
        val repo = FakeLeagueRepo()
        val players = (0 until 21).map { i -> repo.player().also { repo.addMatch(campin(played.plusMinutes(i.toLong())), it) } }

        assertEquals(21, service(repo, GameRules.PRODUCTION).assignDue())

        val first = assertNotNull(repo.leagueOf(players.first(), week))
        val last = assertNotNull(repo.leagueOf(players.last(), week))
        assertEquals(1, first.number)
        assertEquals(20, repo.membersOf(first).size)
        assertEquals(2, last.number)
        assertEquals(listOf(players.last()), repo.membersOf(last))
        assertEquals(first.zoneKey, last.zoneKey)
    }

    @Test
    fun fuera_del_area_piloto_no_asigna() {
        val repo = FakeLeagueRepo()
        val medellin = repo.player()
        repo.addMatch(PointMatch(6.25, -75.57, played, "Estadio, Medellín"), medellin)

        assertEquals(0, service(repo, GameRules.PRODUCTION).assignDue())
        assertNull(repo.leagueOf(medellin, week))
        assertTrue(repo.leagues.isEmpty())
    }

    @Test
    fun cuenta_el_centro_de_la_celda_y_no_el_partido() {
        // -73.40 está dentro del área (oeste -73.41), pero su celda (j = -1632)
        // va de -73.44 a -73.395 y el centro (-73.4175) queda fuera.
        val match = PointMatch(5.55, -73.40, played)
        assertTrue(GameRules.TUNJA.contains(match.lat, match.lng))
        assertEquals(false, LeagueService.zoneFor(listOf(match), GameRules.TUNJA)?.inArea)

        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.addMatch(match, p)
        assertEquals(0, service(repo, GameRules.PRODUCTION).assignDue())
    }

    @Test
    fun zone_for_sin_area_siempre_esta_dentro_y_sin_partidos_es_null() {
        assertEquals(true, LeagueService.zoneFor(listOf(PointMatch(6.25, -75.57, played)), area = null)?.inArea)
        assertNull(LeagueService.zoneFor(emptyList(), GameRules.TUNJA))
    }

    @Test
    fun zone_of_mira_solo_la_ventana_de_zona() {
        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.addMatch(campin(now.minusWeeks(LeagueRules.ZONE_WINDOW_WEEKS).minusDays(1)), p)
        assertNull(service(repo).zoneOf(p, now))
        repo.addMatch(campin(), p)
        assertEquals(LeagueZone(LeagueRules.cellOf(5.5523, -73.3489), inArea = true), service(repo).zoneOf(p, now))
    }

    @Test
    fun sin_ficha_no_es_candidato_ni_entra_a_la_liga() {
        val repo = FakeLeagueRepo()
        val sinFicha = UUID.randomUUID()
        repo.addMatch(campin(), sinFicha)

        assertTrue(repo.candidatesToAssign(week).isEmpty())
        assertEquals(0, service(repo).assignDue())
        assertNull(repo.leagueOf(sinFicha, week))
    }

    @Test
    fun puntos_sin_partido_con_puntos_base_en_la_ventana_no_asignan() {
        // Por ejemplo, solo compañerismo: tiene puntos esta semana pero no zona.
        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.addPoints(p, 5, played)

        assertEquals(listOf(p), repo.candidatesToAssign(week))
        assertEquals(0, service(repo).assignDue())
    }

    @Test
    fun una_semana_anterior_sin_cerrar_bloquea_la_asignacion() {
        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.addMatch(campin(), p)
        val previous = repo.openLeague(week.minusWeeks(1))

        assertEquals(0, service(repo).assignDue())
        assertNull(repo.leagueOf(p, week))

        previous.closed = true
        assertEquals(1, service(repo).assignDue())
    }

    @Test
    fun hereda_la_division_de_su_ultima_semana_cerrada() {
        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.closedWeek(p, week.minusWeeks(3), LeagueDivision.GOLD)
        repo.closedWeek(p, week.minusWeeks(1), LeagueDivision.SILVER)
        repo.addMatch(campin(), p)

        service(repo).assignDue()

        assertEquals(LeagueDivision.SILVER, repo.leagueOf(p, week)?.division)
    }

    @Test
    fun la_misma_zona_en_divisiones_distintas_va_a_grupos_distintos() {
        val repo = FakeLeagueRepo()
        val bronce = repo.player()
        val plata = repo.player()
        repo.closedWeek(plata, week.minusWeeks(1), LeagueDivision.SILVER)
        repo.addMatch(campin(), bronce, plata)

        assertEquals(2, service(repo).assignDue())

        val a = assertNotNull(repo.leagueOf(bronce, week))
        val b = assertNotNull(repo.leagueOf(plata, week))
        assertFalse(a.id == b.id)
        assertEquals(a.zoneKey, b.zoneKey)
        assertEquals(1, b.number)
    }

    @Test
    fun el_segundo_ciclo_no_duplica_y_el_nuevo_entra_al_mismo_grupo() {
        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.addMatch(campin(), p)
        val leagues = service(repo)

        assertEquals(1, leagues.assignDue())
        assertEquals(0, leagues.assignDue())
        assertEquals(1, repo.members.count { it.playerId == p })

        val q = repo.player()
        repo.addMatch(campin(played.plusHours(1)), q)
        assertEquals(1, leagues.assignDue())
        assertEquals(repo.leagueOf(p, week)?.id, repo.leagueOf(q, week)?.id)
        assertEquals(1, repo.leagues.size)
    }

    // ── Cierre semanal ────────────────────────────────────────────────────────

    @Test
    fun en_un_grupo_de_6_en_plata_suben_3_bajan_2_y_uno_se_queda() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(60, 50, 40, 30, 20, 10))

        assertEquals(1, service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks())

        val league = assertNotNull(repo.leagueOf(players.first(), week))
        assertTrue(league.closed)
        assertEquals(closeAt, league.closedAt)
        val members = players.map { assertNotNull(repo.memberOf(it, week)) }
        assertEquals(listOf(1, 2, 3, 4, 5, 6), members.map { it.finalRank })
        assertEquals(listOf(60, 50, 40, 30, 20, 10), members.map { it.finalPoints })
        assertEquals(
            List(3) { LeagueOutcome.PROMOTED } + LeagueOutcome.STAYED + List(2) { LeagueOutcome.DEMOTED },
            members.map { it.outcome },
        )
        assertEquals(
            List(3) { LeagueDivision.GOLD } + LeagueDivision.SILVER + List(2) { LeagueDivision.BRONZE },
            members.map { it.divisionAfter },
        )
    }

    @Test
    fun un_empate_en_la_frontera_de_ascenso_lo_gana_quien_llego_antes_y_no_sube_de_mas() {
        val repo = FakeLeagueRepo()
        // El 3.º y el 4.º terminan con 30, pero el 3.º completó sus 30 al día siguiente.
        val players = repo.silverPlayers(listOf(50, 40, 20, 30, 20, 10))
        repo.addPoints(players[2], 10, played.plusHours(10))

        service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks()

        val slow = assertNotNull(repo.memberOf(players[2], week))
        val fast = assertNotNull(repo.memberOf(players[3], week))
        assertEquals(30, slow.finalPoints)
        assertEquals(30, fast.finalPoints)
        assertEquals(3, fast.finalRank)
        assertEquals(LeagueOutcome.PROMOTED, fast.outcome)
        assertEquals(4, slow.finalRank)
        assertEquals(LeagueOutcome.STAYED, slow.outcome)
        assertEquals(3, repo.members.count { it.week == week && it.outcome == LeagueOutcome.PROMOTED })
    }

    @Test
    fun un_grupo_por_debajo_del_minimo_queda_anulado_sin_moverse_ni_avisar() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(50, 40, 30, 20, 10))

        assertEquals(1, service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks())

        players.forEach { p ->
            val m = assertNotNull(repo.memberOf(p, week))
            assertEquals(LeagueOutcome.VOID, m.outcome)
            assertEquals(LeagueDivision.SILVER, m.divisionAfter)
        }
        assertEquals(0, service(repo, GameRules.PRODUCTION, closeAt.withHour(8)).sendResultPushes())
        assertTrue(fcm.sent.isEmpty())
    }

    @Test
    fun antes_de_las_00_05_del_lunes_no_cierra() {
        val repo = FakeLeagueRepo()
        repo.silverPlayers(listOf(30, 20), GameRules.TESTING)

        assertEquals(0, service(repo, at = closeAt.minusMinutes(1)).closeDueWeeks())
        assertTrue(repo.leagues.filter { it.week == week }.none { it.closed })

        assertEquals(1, service(repo, at = closeAt).closeDueWeeks())
    }

    @Test
    fun tras_cerrar_la_semana_nueva_se_asigna_y_hereda_la_division_de_salida() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(60, 50, 40, 30, 20, 10))
        val monday = closeAt.plusMinutes(1)
        players.forEachIndexed { i, p -> repo.addMatch(campin(monday.plusMinutes(i.toLong())), p) }
        val leagues = service(repo, GameRules.PRODUCTION, monday.plusHours(1))

        // Con la semana anterior abierta, la nueva no se asigna; tras el cierre, sí.
        assertEquals(0, leagues.assignDue())
        assertEquals(1, leagues.closeDueWeeks())
        assertEquals(6, leagues.assignDue())

        assertEquals(
            List(3) { LeagueDivision.GOLD } + LeagueDivision.SILVER + List(2) { LeagueDivision.BRONZE },
            players.map { repo.leagueOf(it, nextWeek)?.division },
        )
        // Otra vuelta no cambia nada.
        assertEquals(0, leagues.closeDueWeeks())
        assertEquals(0, leagues.assignDue())
    }

    @Test
    fun el_candidato_rezagado_entra_al_grupo_antes_del_cierre() {
        val repo = FakeLeagueRepo()
        val group = repo.silverPlayers(listOf(60, 50, 40, 30, 20, 10))
        // Sumó su primer punto el domingo por la noche, después del último ciclo.
        val late = repo.player()
        repo.closedWeek(late, week.minusWeeks(1), LeagueDivision.SILVER)
        repo.addMatch(campin(LocalDateTime.of(2026, 12, 6, 23, 0)), late, points = 100)

        assertEquals(1, service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks())

        val league = assertNotNull(repo.leagueOf(late, week))
        assertEquals(repo.leagueOf(group.first(), week)?.id, league.id)
        val m = assertNotNull(repo.memberOf(late, week))
        assertEquals(1, m.finalRank)
        assertEquals(LeagueOutcome.PROMOTED, m.outcome)
    }

    /**
     * Tres grupos de 5 en la misma zona (perfil de pruebas) y un cierre que se
     * cae en el segundo: el primero queda cerrado y los otros dos, abiertos.
     */
    private fun halfClosed(repo: FakeLeagueRepo): List<FakeLeague> {
        repo.silverPlayers((1..15).map { it * 10 }, GameRules.TESTING)
        val groups = repo.dueLeagues(week).map { r -> repo.leagues.first { it.id == r.id } }
        assertEquals(3, groups.size)
        repo.failClosing = groups[1].id
        assertFailsWith<IllegalStateException> { service(repo, at = closeAt).closeDueWeeks() }
        repo.failClosing = null
        assertTrue(groups[0].closed)
        assertFalse(groups[1].closed)
        assertFalse(groups[2].closed)
        return groups
    }

    @Test
    fun el_cierre_retomado_solo_procesa_los_grupos_abiertos_y_nadie_sube_dos_veces() {
        val repo = FakeLeagueRepo()
        val groups = halfClosed(repo)
        val firstResults = repo.members.filter { it.leagueId == groups[0].id }.map { it.copy() }
        val callsBefore = repo.closeCalls

        assertEquals(2, service(repo, at = closeAt.plusMinutes(1)).closeDueWeeks())

        assertEquals(2, repo.closeCalls - callsBefore, "el grupo ya cerrado no se vuelve a cerrar")
        assertTrue(groups.all { it.closed })
        assertEquals(closeAt, groups[0].closedAt)
        assertEquals(firstResults, repo.members.filter { it.leagueId == groups[0].id })
        // Perfil de pruebas: sube uno por grupo.
        assertEquals(3, repo.members.count { it.week == week && it.outcome == LeagueOutcome.PROMOTED })
        assertEquals(0, service(repo, at = closeAt.plusMinutes(2)).closeDueWeeks())
    }

    @Test
    fun el_cierre_retomado_no_mete_gente_nueva_en_esa_semana() {
        val repo = FakeLeagueRepo()
        halfClosed(repo)
        val late = repo.player()
        repo.addMatch(campin(LocalDateTime.of(2026, 12, 6, 23, 0)), late)

        assertEquals(2, service(repo, at = closeAt.plusMinutes(1)).closeDueWeeks())

        assertNull(repo.leagueOf(late, week))
        assertEquals(15, repo.members.count { it.week == week })
    }

    // ── Avisos de ascenso y descenso ─────────────────────────────────────────

    @Test
    fun el_aviso_espera_a_las_8_sale_una_vez_y_solo_a_quien_sube_o_baja() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(60, 50, 40, 30, 20, 10))
        service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks()

        assertEquals(0, service(repo, GameRules.PRODUCTION, closeAt).sendResultPushes())
        assertEquals(0, service(repo, GameRules.PRODUCTION, closeAt.withHour(7).withMinute(59)).sendResultPushes())
        assertTrue(fcm.sent.isEmpty())

        assertEquals(5, service(repo, GameRules.PRODUCTION, closeAt.withHour(8).withMinute(0)).sendResultPushes())
        assertEquals(0, service(repo, GameRules.PRODUCTION, closeAt.withHour(9)).sendResultPushes())
        assertEquals(5, fcm.sent.size)

        val (_, title, data) = pushesTo(players[0]).single()
        assertEquals("¡Subiste a Oro!", title)
        assertEquals(LeagueService.LEAGUE_PROMOTED, data["type"])
        assertEquals("gold", data["division"])
        val (_, demotedTitle, demotedData) = pushesTo(players[5]).single()
        assertEquals("Bajaste a Bronce", demotedTitle)
        assertEquals(LeagueService.LEAGUE_DEMOTED, demotedData["type"])
        assertEquals("bronze", demotedData["division"])
        assertTrue(pushesTo(players[3]).isEmpty(), "quien se quedó no recibe aviso")
    }

    @Test
    fun un_cierre_de_hace_mas_de_24_horas_ya_no_avisa() {
        val repo = FakeLeagueRepo()
        repo.silverPlayers(listOf(60, 50, 40, 30, 20, 10))
        service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks()

        assertEquals(0, service(repo, GameRules.PRODUCTION, closeAt.plusDays(1).withHour(8)).sendResultPushes())
        assertTrue(fcm.sent.isEmpty())
    }

    @Test
    fun si_el_tope_diario_frena_el_aviso_queda_marcado_y_no_se_reintenta() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(60, 50, 40, 30, 20, 10))
        service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks()
        val eight = closeAt.withHour(8).withMinute(0)
        // Ese lunes ya le salió una insignia.
        pushDays.tryReservePush(players[0], eight.toLocalDate(), BadgeService.BADGE_EARNED, eight)

        assertEquals(4, service(repo, GameRules.PRODUCTION, eight).sendResultPushes())
        assertNotNull(repo.memberOf(players[0], week)?.notifiedAt)
        assertEquals(0, service(repo, GameRules.PRODUCTION, eight.plusHours(1)).sendResultPushes())
        assertTrue(pushesTo(players[0]).isEmpty())
    }

    // --- GET /leagues/current y el bloque de la temporada ---

    @Test
    fun sin_puntos_esta_semana_la_liga_es_not_joined_y_en_bronce() {
        val repo = FakeLeagueRepo()
        val p = repo.player()

        val current = service(repo).current(p)

        assertEquals(LeagueStatus.NOT_JOINED, current.status)
        assertEquals(LeagueDivision.BRONZE, current.division)
        assertEquals(week, current.weekStart)
        assertEquals(week.plusDays(6), current.weekEnd)
        assertEquals(now.toLocalDate(), current.today)
        assertTrue(current.standings.isEmpty())
        assertNull(current.zoneName)
        assertNull(current.lastResult)
    }

    @Test
    fun con_puntos_dentro_del_area_y_sin_grupo_es_pending() {
        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.addMatch(campin(), p)

        val current = service(repo, GameRules.PRODUCTION).current(p)

        assertEquals(LeagueStatus.PENDING, current.status)
        assertTrue(current.standings.isEmpty())
    }

    @Test
    fun con_puntos_en_una_zona_fuera_del_area_es_outside_area() {
        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.addMatch(PointMatch(6.25, -75.57, played, "Estadio, Medellín"), p)

        assertEquals(LeagueStatus.OUTSIDE_AREA, service(repo, GameRules.PRODUCTION).current(p).status)
    }

    @Test
    fun con_puntos_pero_sin_partidos_en_la_ventana_de_zona_es_pending_y_no_outside_area() {
        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.addPoints(p, 10, played)

        assertEquals(LeagueStatus.PENDING, service(repo, GameRules.PRODUCTION).current(p).status)
    }

    @Test
    fun con_grupo_es_active_con_la_tabla_ordenada_y_marca_al_que_llama() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(10, 50, 30))
        repo.names[players[1]] = "Camila" to "https://img/c.png"

        val current = service(repo, GameRules.PRODUCTION).current(players[0])

        assertEquals(LeagueStatus.ACTIVE, current.status)
        assertEquals(LeagueDivision.SILVER, current.division)
        assertNotNull(current.zoneName)
        assertEquals(listOf(players[1], players[2], players[0]), current.standings.map { it.playerId })
        assertEquals(listOf(1, 2, 3), current.standings.map { it.rank })
        assertEquals(listOf(50, 30, 10), current.standings.map { it.points })
        assertEquals(listOf(false, false, true), current.standings.map { it.isMe })
        assertEquals("Camila", current.standings[0].name)
        assertEquals("https://img/c.png", current.standings[0].avatarUrl)
        assertNull(current.standings[1].avatarUrl)
    }

    @Test
    fun promote_y_demote_salen_ajustados_a_la_division_y_a_las_reglas() {
        val repo = FakeLeagueRepo()
        val bronze = repo.player()
        val diamond = repo.player().also { repo.closedWeek(it, week.minusWeeks(1), LeagueDivision.DIAMOND) }
        val silver = repo.player().also { repo.closedWeek(it, week.minusWeeks(1), LeagueDivision.SILVER) }
        val svc = service(repo, GameRules.PRODUCTION)

        svc.current(bronze).let {
            assertEquals(LeagueDivision.BRONZE, it.division)
            assertEquals(3, it.promoteCount)
            assertEquals(0, it.demoteCount)
        }
        svc.current(diamond).let {
            assertEquals(LeagueDivision.DIAMOND, it.division)
            assertEquals(0, it.promoteCount)
            assertEquals(2, it.demoteCount)
        }
        svc.current(silver).let {
            assertEquals(3, it.promoteCount)
            assertEquals(2, it.demoteCount)
            assertEquals(GameRules.PRODUCTION.leagueMinMembers, it.minMembers)
        }
    }

    @Test
    fun en_un_grupo_de_bronce_activo_no_hay_descensos() {
        val repo = FakeLeagueRepo()
        val p = repo.player()
        repo.addMatch(campin(), p)
        service(repo, GameRules.PRODUCTION).assignDue()

        val current = service(repo, GameRules.PRODUCTION).current(p)

        assertEquals(LeagueStatus.ACTIVE, current.status)
        assertEquals(0, current.demoteCount)
        assertEquals(3, current.promoteCount)
    }

    @Test
    fun el_ultimo_resultado_trae_las_divisiones_el_puesto_y_si_ya_se_vio() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(60, 50, 40, 30, 20, 10))
        service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks()
        val after = service(repo, GameRules.PRODUCTION, closeAt.plusHours(1))

        val first = assertNotNull(after.current(players[0]).lastResult)
        assertEquals(week, first.weekStart)
        assertEquals(LeagueOutcome.PROMOTED, first.outcome)
        assertEquals(LeagueDivision.SILVER, first.divisionBefore)
        assertEquals(LeagueDivision.GOLD, first.divisionAfter)
        assertEquals(1, first.rank)
        assertFalse(first.seen)
        // La división vigente ya es la de salida.
        assertEquals(LeagueDivision.GOLD, after.current(players[0]).division)
        assertEquals(LeagueDivision.BRONZE, after.current(players[5]).division)
        assertEquals(LeagueOutcome.DEMOTED, after.current(players[5]).lastResult?.outcome)
    }

    @Test
    fun seen_deja_el_ultimo_resultado_como_visto() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(60, 50, 40, 30, 20, 10))
        service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks()
        val after = service(repo, GameRules.PRODUCTION, closeAt.plusHours(1))

        after.markResultSeen(players[0], week)

        assertTrue(assertNotNull(after.current(players[0]).lastResult).seen)
        assertFalse(assertNotNull(after.current(players[1]).lastResult).seen, "el de otro jugador sigue sin verse")
    }

    @Test
    fun seen_de_otra_semana_o_de_una_semana_sin_cerrar_se_ignora() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(60, 50, 40, 30, 20, 10))
        service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks()
        val after = service(repo, GameRules.PRODUCTION, closeAt.plusHours(1))

        after.markResultSeen(players[0], week.minusWeeks(3))
        after.markResultSeen(players[0], nextWeek)

        assertFalse(assertNotNull(after.current(players[0]).lastResult).seen)
    }

    @Test
    fun seen_antes_del_cierre_no_marca_nada() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(60, 50, 40))

        service(repo, GameRules.PRODUCTION).markResultSeen(players[0], week)

        assertNull(repo.memberOf(players[0], week)?.seenAt)
    }

    @Test
    fun el_resumen_con_grupo_trae_puesto_y_miembros() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(10, 50, 30))

        val summary = service(repo, GameRules.PRODUCTION).summary(players[2])

        assertEquals(LeagueStatus.ACTIVE, summary.status)
        assertEquals(LeagueDivision.SILVER, summary.division)
        assertEquals(2, summary.rank)
        assertEquals(3, summary.members)
        assertNull(summary.unseenOutcome)
    }

    @Test
    fun el_resumen_trae_el_ascenso_o_descenso_sin_ver_y_lo_quita_al_verlo() {
        val repo = FakeLeagueRepo()
        val players = repo.silverPlayers(listOf(60, 50, 40, 30, 20, 10))
        service(repo, GameRules.PRODUCTION, closeAt).closeDueWeeks()
        val after = service(repo, GameRules.PRODUCTION, closeAt.plusHours(1))

        val promoted = after.summary(players[0])
        assertEquals(LeagueOutcome.PROMOTED, promoted.unseenOutcome)
        assertEquals(LeagueStatus.NOT_JOINED, promoted.status)
        assertNull(promoted.rank)
        assertEquals(0, promoted.members)
        assertEquals(LeagueOutcome.DEMOTED, after.summary(players[5]).unseenOutcome)
        assertNull(after.summary(players[3]).unseenOutcome, "quedarse no se celebra")

        after.markResultSeen(players[0], week)
        assertNull(after.summary(players[0]).unseenOutcome)
    }
}
