package com.eldraft.backend.service

import com.eldraft.backend.notifications.GamificationNotifier
import com.eldraft.backend.notifications.PushCopy
import com.eldraft.backend.repository.PointRow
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

class BadgeServiceTest {

    /** Lanzamiento: lunes 30 de noviembre de 2026, 08:00. */
    private val launch = LocalDateTime.of(2026, 11, 30, 8, 0)
    /** Miércoles 2 de diciembre, 19:00. */
    private val start = LocalDateTime.of(2026, 12, 2, 19, 0)
    private val organizer = UUID.randomUUID()
    private val players = List(6) { UUID.randomUUID() }
    private val points = FakePointsRepo(since = launch)
    private val badgeRepo = FakeBadgeRepo(points)
    private val questRepo = FakeQuestRepo(points)
    private val streaks = FakeStreakRepo()
    private val fcm = FakeFcm()
    private val tokens = (players + organizer).associateWith { "token-$it" }

    private fun service(at: LocalDateTime): BadgeService {
        val clock = clockAt(at)
        val notifier = GamificationNotifier(streaks, FakeUsers(tokens), fcm, clock)
        return BadgeService(badgeRepo, points, QuestService(questRepo, badgeRepo, points, clock), notifier, clock)
    }

    private fun settle(at: LocalDateTime) = TrustPointsService(points, clockAt(at)).settleDueMatches()

    private fun settleSportsmanship(at: LocalDateTime) = TrustPointsService(points, clockAt(at)).settleDueSportsmanship()

    /** Partido con [count] jugadores (sin el organizador) aprobados de víspera, que escanearon a [scan]. */
    private fun matchWith(count: Int, at: LocalDateTime = start, scan: LocalDateTime = at): UUID {
        val id = points.addMatch(organizer, at)
        players.take(count).forEach {
            points.scan(id, it, scan)
            badgeRepo.postulate(id, it, "Defensa", at.minusDays(1))
        }
        return id
    }

    private fun keysOf(player: UUID) = badgeRepo.badgesOf(player).map { it.key }.toSet()

    private fun pushesTo(player: UUID) = fcm.sent.filter { it.first == tokens.getValue(player) }

    @Test
    fun una_insignia_nunca_se_gana_dos_veces() {
        val id = matchWith(4)
        settle(start.plusMinutes(46))
        assertEquals(1, service(start.plusMinutes(47)).evaluateDue())
        assertEquals(setOf("debut"), keysOf(players[0]))
        assertEquals(id, badgeRepo.badgesOf(players[0]).single().convocatoryId)
        assertEquals(0, service(start.plusMinutes(48)).evaluateDue())

        // Aunque se reabra el marcador (un reinicio), ni se duplica ni se vuelve a avisar.
        badgeRepo.baseMarkers.clear()
        assertEquals(1, service(start.plusDays(1).withHour(10)).evaluateDue())
        assertEquals(1, badgeRepo.badgesOf(players[0]).size)
        assertEquals(1, pushesTo(players[0]).size)
    }

    @Test
    fun partido_con_3_asistentes_no_da_nada() {
        val id = matchWith(3)
        settle(start.plusMinutes(46))
        assertEquals(1, service(start.plusMinutes(47)).evaluateDue())
        assertNotNull(badgeRepo.baseMarkers[id])
        assertTrue(badgeRepo.badges.isEmpty())
        assertTrue(questRepo.rows.isEmpty())
        assertTrue(fcm.sent.isEmpty())
    }

    @Test
    fun el_tercer_partido_del_dia_no_cuenta() {
        val day = LocalDate.of(2026, 12, 3)
        val first = matchWith(4, at = day.atTime(5, 0))
        matchWith(4, at = day.atTime(6, 0))
        matchWith(4, at = day.atTime(7, 0))
        settle(day.atTime(8, 0))
        assertEquals(3, service(day.atTime(8, 1)).evaluateDue())
        // Tres antes de las 8, pero el tercero quedó topado: solo 2 verificados.
        assertFalse("madrugador" in keysOf(players[0]))
        assertEquals(first, badgeRepo.badgesOf(players[0]).single { it.key == "debut" }.convocatoryId)

        val friday = matchWith(4, at = day.plusDays(1).atTime(6, 0))
        settle(day.plusDays(1).atTime(8, 0))
        service(day.plusDays(1).atTime(8, 1)).evaluateDue()
        assertEquals(friday, badgeRepo.badgesOf(players[0]).single { it.key == "madrugador" }.convocatoryId)
    }

    @Test
    fun un_partido_anterior_al_lanzamiento_no_cuenta() {
        // Domingo 29, antes del lanzamiento, con filas de puntos (de otra época).
        val old = points.addMatch(organizer, LocalDateTime.of(2026, 11, 29, 6, 0))
        points.scan(old, players[0], LocalDateTime.of(2026, 11, 29, 6, 0))
        points.matches[old] = points.matches.getValue(old).copy(pointsSettledAt = LocalDateTime.of(2026, 11, 29, 6, 46))
        points.rows += old to PointRow(players[0], PointReason.ATTENDANCE, 20, LocalDate.of(2026, 11, 29), LocalDate.of(2026, 11, 23), LocalDateTime.of(2026, 11, 29, 6, 46))

        matchWith(4, at = LocalDateTime.of(2026, 12, 3, 6, 0))
        matchWith(4, at = LocalDateTime.of(2026, 12, 4, 6, 0))
        settle(LocalDateTime.of(2026, 12, 4, 8, 0))
        assertEquals(2, service(LocalDateTime.of(2026, 12, 4, 8, 1)).evaluateDue())

        assertNull(badgeRepo.baseMarkers[old], "el partido viejo ni se evalúa")
        assertFalse("madrugador" in keysOf(players[0]), "3 madrugadas contando la de antes del lanzamiento")
    }

    @Test
    fun dos_insignias_en_un_partido_salen_en_una_sola_push() {
        val id = matchWith(4)
        // players[0] se postuló media hora antes: Debut + Salvavidas.
        badgeRepo.postulate(id, players[0], "Defensa", start.minusMinutes(30))
        settle(start.plusMinutes(46))
        service(start.plusMinutes(47)).evaluateDue()

        assertEquals(setOf("debut", "salvavidas"), keysOf(players[0]))
        val push = pushesTo(players[0]).single()
        assertEquals(PushCopyTitles.SEVERAL, push.second)
        assertEquals("badge_earned", push.third["type"])
        // Los demás, una sola insignia.
        assertEquals(PushCopyTitles.ONE, pushesTo(players[1]).single().second)
    }

    @Test
    fun en_horario_silencioso_la_insignia_queda_y_no_sale_push() {
        val at = start.withHour(20).withMinute(30)
        matchWith(4, at = at)
        settle(at.plusMinutes(46))
        service(at.plusMinutes(47)).evaluateDue() // 21:17

        assertEquals(setOf("debut"), keysOf(players[0]))
        assertNull(badgeRepo.badgesOf(players[0]).single().seenAt, "queda sin ver: la app la celebra al entrar")
        assertTrue(fcm.sent.isEmpty())
        assertTrue(streaks.pushes.isEmpty(), "el silencio no gasta el aviso del día")
    }

    @Test
    fun reinicio_entre_award_y_el_marcador_no_repite_push() {
        val id = matchWith(4)
        badgeRepo.failMarkOn = id
        settle(start.plusMinutes(46))
        assertEquals(0, service(start.plusMinutes(47)).evaluateDue())
        assertNull(badgeRepo.baseMarkers[id])
        assertEquals(setOf("debut"), keysOf(players[0]))

        // Al día siguiente (con el aviso del día libre) se retoma: marca y no repite.
        assertEquals(1, service(start.plusDays(1).withHour(10)).evaluateDue())
        assertNotNull(badgeRepo.baseMarkers[id])
        assertEquals(1, badgeRepo.badgesOf(players[0]).size)
        assertEquals(1, pushesTo(players[0]).size)
    }

    @Test
    fun companero_de_oro_se_decide_con_la_foto_de_las_24_h() {
        val ids = (0L until 10L).map { d ->
            val at = start.plusDays(d)
            matchWith(4, at = at).also {
                points.rate(it, players[0], 5)
                points.rate(it, players[0], 5)
            }
        }
        ids.forEachIndexed { d, id ->
            val at = start.plusDays(d.toLong())
            settle(at.plusMinutes(46))
            service(at.plusMinutes(47)).evaluateDue()
            assertFalse("companero_de_oro" in keysOf(players[0]), "el reparto base nunca la da")
            settleSportsmanship(at.plusHours(24))
            service(at.plusHours(24).plusMinutes(1)).evaluateDueSportsmanship()
            assertEquals(d == 9, "companero_de_oro" in keysOf(players[0]), "partido ${d + 1}")
            assertNotNull(badgeRepo.sportsmanshipMarkers[id])
        }
        assertEquals(ids[9], badgeRepo.badgesOf(players[0]).single { it.key == "companero_de_oro" }.convocatoryId)
        // Sin notas, los demás no la ganan.
        assertFalse("companero_de_oro" in keysOf(players[1]))
    }

    @Test
    fun resumen_pendiente_proyecta_y_ya_evaluado_muestra_las_ganadas() {
        val id = matchWith(2)
        badgeRepo.postulate(id, players[0], "Arquero", start.minusMinutes(20))
        val pending = assertNotNull(service(start.plusMinutes(5)).matchBadges(id, players[0]))
        assertEquals(MatchBadgesStatus.PENDING, pending.status)
        assertEquals(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS), pending.keys)

        points.scan(id, players[2], start)
        points.scan(id, players[3], start)
        settle(start.plusMinutes(46))
        // Liquidados los puntos pero sin evaluar las insignias: siguen en juego.
        assertEquals(MatchBadgesStatus.PENDING, service(start.plusMinutes(46)).matchBadges(id, players[0])?.status)
        assertEquals(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS), service(start.plusMinutes(46)).matchBadges(id, players[0])?.keys)

        service(start.plusMinutes(47)).evaluateDue()
        val awarded = assertNotNull(service(start.plusMinutes(50)).matchBadges(id, players[0]))
        assertEquals(MatchBadgesStatus.AWARDED, awarded.status)
        assertEquals(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS), awarded.keys)

        // En el siguiente partido, lo ya ganado no vuelve a salir en juego.
        val next = matchWith(4, at = start.plusDays(1))
        val again = assertNotNull(service(start.plusDays(1).plusMinutes(5)).matchBadges(next, players[0]))
        assertEquals(MatchBadgesStatus.PENDING, again.status)
        assertTrue(again.keys.isEmpty())
    }

    @Test
    fun resumen_de_partido_sin_4_cancelado_o_sin_escanear() {
        val short = matchWith(3)
        settle(start.plusMinutes(46))
        val view = assertNotNull(service(start.plusMinutes(46)).matchBadges(short, players[0]))
        assertEquals(MatchBadgesView(MatchBadgesStatus.AWARDED, emptyList()), view)

        val cancelled = points.addMatch(organizer, start.plusDays(1), status = "cancelled")
        points.scan(cancelled, players[0], start.plusDays(1))
        assertNull(service(start.plusDays(1)).matchBadges(cancelled, players[0]))

        val other = matchWith(1, at = start.plusDays(2))
        assertNull(service(start.plusDays(2)).matchBadges(other, players[4]))
    }

    @Test
    fun resumen_sale_aunque_falle_el_bloque_de_insignias() {
        val id = matchWith(4)
        streaks.profiles[players[0]] = StreakState(0, 0, 1)
        badgeRepo.broken = true
        val clock = clockAt(start.plusMinutes(5))
        val quests = QuestService(questRepo, badgeRepo, points, clock)
        val notifier = GamificationNotifier(streaks, FakeUsers(tokens), fcm, clock)
        val season = SeasonService(
            points,
            streaks,
            TrustPointsService(points, clock),
            quests,
            BadgeService(badgeRepo, points, quests, notifier, clock),
            CardService(FakeCardRepository(), badgeRepo, points, GameRules.PRODUCTION, clock),
            LeagueService(FakeLeagueRepo(), notifier, clock),
            clock,
        )
        val extras = season.summaryExtras(id, players[0])
        assertNull(extras.badges)
        assertEquals(MatchPointsStatus.PENDING, extras.points?.status)
        assertNotNull(extras.streak)
    }

    @Test
    fun el_catalogo_sale_completo_en_orden_con_avance() {
        matchWith(4, scan = start.minusMinutes(10))
        settle(start.plusMinutes(46))
        service(start.plusMinutes(47)).evaluateDue()

        val all = service(start.plusMinutes(50)).badges(players[0])
        assertEquals(BadgeKey.entries, all.map { it.key })
        val debut = all.first { it.key == BadgeKey.DEBUT }
        assertTrue(debut.earned)
        assertEquals(start.plusMinutes(47), debut.earnedAt)
        assertFalse(debut.seen)
        val puntual = all.first { it.key == BadgeKey.PUNTUAL }
        assertFalse(puntual.earned)
        assertEquals(1, puntual.progress)
        assertEquals(5, puntual.goal)
        assertNull(puntual.earnedAt)
    }

    @Test
    fun marcar_vistas_ignora_claves_desconocidas_y_exige_lista() {
        matchWith(4)
        settle(start.plusMinutes(46))
        service(start.plusMinutes(47)).evaluateDue()
        assertFailsWith<IllegalArgumentException> { service(start.plusHours(1)).markSeen(players[0], emptyList()) }

        service(start.plusHours(1)).markSeen(players[0], listOf("debut", "clave_inventada"))
        assertEquals(start.plusHours(1), badgeRepo.badgesOf(players[0]).single().seenAt)
        assertTrue(service(start.plusHours(1)).badges(players[0]).first().seen)
        // Solo las de quien llama.
        assertNull(badgeRepo.badgesOf(players[1]).single().seenAt)
    }

    /** Los títulos de [PushCopy.badgeEarned]. */
    private object PushCopyTitles {
        val ONE = PushCopy.badgeEarned(listOf("Debut")).title
        val SEVERAL = PushCopy.badgeEarned(listOf("Debut", "Salvavidas")).title
    }

    // --- perfil de pruebas (GameRules.TESTING) ---

    private fun testingService(at: LocalDateTime): BadgeService {
        val clock = clockAt(at)
        val notifier = GamificationNotifier(streaks, FakeUsers(tokens), fcm, clock, GameRules.TESTING)
        return BadgeService(badgeRepo, points, QuestService(questRepo, badgeRepo, points, clock), notifier, clock, GameRules.TESTING)
    }

    @Test
    fun con_el_perfil_de_pruebas_organizador_de_hierro_sale_con_2_partidos() {
        // El organizador solo, escaneando: con el mínimo de 1 asistente, cada partido es verificado.
        val first = points.addMatch(organizer, start)
        points.scan(first, organizer, start.minusMinutes(1))
        val second = points.addMatch(organizer, start.plusHours(1))
        points.scan(second, organizer, start.plusHours(1).minusMinutes(1))

        TrustPointsService(points, clockAt(start.plusMinutes(6)), GameRules.TESTING).settleDueMatches()
        testingService(start.plusMinutes(7)).evaluateDue()
        assertFalse(BadgeKey.ORGANIZADOR_DE_HIERRO.key in keysOf(organizer))

        TrustPointsService(points, clockAt(start.plusHours(1).plusMinutes(6)), GameRules.TESTING).settleDueMatches()
        testingService(start.plusHours(1).plusMinutes(7)).evaluateDue()
        assertTrue(BadgeKey.ORGANIZADOR_DE_HIERRO.key in keysOf(organizer))
        assertEquals(second, badgeRepo.badgesOf(organizer).single { it.key == BadgeKey.ORGANIZADOR_DE_HIERRO.key }.convocatoryId)
    }

    @Test
    fun me_badges_muestra_la_meta_efectiva_del_perfil() {
        matchWith(1)
        TrustPointsService(points, clockAt(start.plusMinutes(6)), GameRules.TESTING).settleDueMatches()
        val testingView = testingService(start.plusMinutes(7)).badges(players[0]).associateBy { it.key }
        assertEquals(
            listOf(1, 1, 2, 2, 2, 2, 2, 2, 2),
            BadgeKey.entries.map { testingView.getValue(it).goal },
        )
        assertEquals(1, testingView.getValue(BadgeKey.DEBUT).progress)
        assertEquals(1, testingView.getValue(BadgeKey.MADRUGADOR).progress) // a las 19:00, cuenta en pruebas

        val productionView = service(start.plusMinutes(7)).badges(players[0]).associateBy { it.key }
        assertEquals(
            listOf(1, 1, 5, 10, 5, 10, 10, 10, 3),
            BadgeKey.entries.map { productionView.getValue(it).goal },
        )
        assertEquals(0, productionView.getValue(BadgeKey.MADRUGADOR).progress)
    }
}
