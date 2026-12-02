package com.eldraft.backend.service

import com.eldraft.backend.repository.PointRow
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CardServiceTest {

    private val launch = LocalDateTime.of(2026, 11, 1, 0, 0)
    private val now = LocalDateTime.of(2026, 12, 2, 19, 0)
    /** Inicio del partido cuyas ausencias se declaran (ya pasó). */
    private val start = now.minusHours(2)

    private val points = FakePointsRepo(since = launch)
    private val badgeRepo = FakeBadgeRepo(points)
    private val cardRepo = FakeCardRepository()

    private val organizer = UUID.randomUUID()
    private val a = UUID.randomUUID()
    private val b = UUID.randomUUID()
    private val c = UUID.randomUUID()
    private val match = UUID.randomUUID()

    private fun service(at: LocalDateTime = now, rules: GameRules = GameRules.PRODUCTION) =
        CardService(cardRepo, badgeRepo, points, rules, clockAt(at))

    /** Un partido verificado de [player] que empieza en [at]: fila base de puntos y escaneo. */
    private fun played(player: UUID, at: LocalDateTime): UUID {
        val id = points.addMatch(organizerId = UUID.randomUUID(), scheduledAt = at)
        points.scan(id, player, at)
        points.rows += id to PointRow(player, PointReason.ATTENDANCE, 20, at.toLocalDate(), at.toLocalDate(), at)
        return id
    }

    // --- Emisión ---

    @Test
    fun la_cancelacion_tardia_da_amarilla_al_organizador_desde_ahora() {
        service().onLateCancel(organizer, match)

        val card = cardRepo.of(organizer).single()
        assertEquals(CardReason.LATE_CANCEL, card.reason)
        assertEquals(match, card.convocatoryId)
        assertEquals(now, card.issuedAt)
        assertEquals(now, card.countsFrom)
    }

    @Test
    fun el_retiro_tardio_da_amarilla_al_jugador_desde_ahora() {
        service().onLateWithdraw(a, match)

        val card = cardRepo.of(a).single()
        assertEquals(CardReason.LATE_WITHDRAW, card.reason)
        assertEquals(now, card.countsFrom)
    }

    @Test
    fun las_ausencias_declaradas_dan_roja_que_cuenta_desde_el_inicio() {
        service().onAbsencesDeclared(match, start, setOf(a, b))

        listOf(a, b).forEach { player ->
            val card = cardRepo.of(player).single()
            assertEquals(CardReason.NO_SHOW, card.reason)
            assertEquals(match, card.convocatoryId)
            assertEquals(now, card.issuedAt)
            assertEquals(start, card.countsFrom)
        }
        assertTrue(cardRepo.of(c).isEmpty())
    }

    @Test
    fun el_consenso_da_roja_al_organizador_y_revoca_las_ausencias_del_partido() {
        service().onAbsencesDeclared(match, start, setOf(a, b))
        val otherMatch = UUID.randomUUID()
        service().onAbsencesDeclared(otherMatch, start.minusDays(1), setOf(c))
        val later = now.plusHours(1)

        service(later).onOrganizerNoShow(match, organizer, start)

        val red = cardRepo.of(organizer).single()
        assertEquals(CardReason.ORGANIZER_NO_SHOW, red.reason)
        assertEquals(start, red.countsFrom)
        assertEquals(later, red.issuedAt)
        assertEquals(listOf(later, later), (cardRepo.of(a) + cardRepo.of(b)).map { it.revokedAt })
        // Las ausencias de otro partido no se tocan.
        assertEquals(null, cardRepo.of(c).single().revokedAt)
    }

    @Test
    fun el_mismo_origen_dos_veces_es_una_sola_fila() {
        val consensusMatch = UUID.randomUUID()
        repeat(2) {
            service().onLateCancel(organizer, match)
            service().onLateWithdraw(a, match)
            service().onAbsencesDeclared(match, start, setOf(b))
            service().onOrganizerNoShow(consensusMatch, organizer, start)
        }
        assertEquals(
            listOf(CardReason.LATE_CANCEL, CardReason.ORGANIZER_NO_SHOW),
            cardRepo.of(organizer).map { it.reason },
        )
        assertEquals(1, cardRepo.of(a).size)
        assertEquals(1, cardRepo.of(b).size)
    }

    // --- La roja sigue a la marca ---

    @Test
    fun redeclarar_sin_b_revoca_su_roja_y_volver_a_marcarlo_restaura_la_misma_fila() {
        service().onAbsencesDeclared(match, start, setOf(a, b))
        val bCard = cardRepo.of(b).single()
        val seen = now.plusMinutes(5)
        service(seen).markSeen(b, listOf(bCard.id.toString()))

        val unmark = now.plusMinutes(10)
        service(unmark).onAbsencesDeclared(match, start, setOf(a))
        assertEquals(unmark, cardRepo.of(b).single().revokedAt)
        assertEquals(null, cardRepo.of(a).single().revokedAt)

        service(now.plusMinutes(20)).onAbsencesDeclared(match, start, setOf(a, b))
        val restored = cardRepo.of(b).single()
        assertEquals(bCard.id, restored.id)
        assertEquals(null, restored.revokedAt)
        assertEquals(seen, restored.seenAt)
        assertEquals(bCard.issuedAt, restored.issuedAt)
        assertEquals(2, cardRepo.rows.size)
    }

    @Test
    fun declarar_el_conjunto_vacio_revoca_todas_las_rojas_del_partido() {
        service().onAbsencesDeclared(match, start, setOf(a, b))
        service().onAbsencesDeclared(match, start, emptySet())
        assertEquals(listOf(now, now), cardRepo.rows.map { it.revokedAt })
    }

    // --- Sin retroactividad ---

    @Test
    fun un_partido_anterior_a_points_since_no_da_tarjetas() {
        val before = launch.minusHours(1)
        service().onAbsencesDeclared(match, before, setOf(a))
        service().onOrganizerNoShow(match, organizer, before)
        // Una amarilla emitida antes del lanzamiento tampoco.
        service(launch.minusMinutes(1)).onLateCancel(organizer, UUID.randomUUID())
        assertTrue(cardRepo.rows.isEmpty())

        // Justo en el lanzamiento sí.
        service().onAbsencesDeclared(match, launch, setOf(a))
        assertEquals(1, cardRepo.rows.size)
    }

    @Test
    fun sin_points_since_no_se_emite_nada() {
        points.since = null
        service().onLateCancel(organizer, match)
        service().onLateWithdraw(a, match)
        service().onAbsencesDeclared(match, start, setOf(b))
        service().onOrganizerNoShow(match, organizer, start)
        assertTrue(cardRepo.rows.isEmpty())
    }

    // --- Lectura ---

    @Test
    fun active_excluye_las_limpias_y_las_revocadas_con_formato_y_hora_del_partido() {
        val d0 = launch.plusDays(1)
        cardRepo.seed(a, CardReason.NO_SHOW, countsFrom = d0, revokedAt = d0.plusHours(3))
        val yellow = cardRepo.seed(a, CardReason.LATE_CANCEL, countsFrom = d0.plusHours(1))
        val red = cardRepo.seed(a, CardReason.NO_SHOW, countsFrom = d0.plusHours(2))
        cardRepo.matchInfo[red.convocatoryId] = "Fútbol 5" to d0.plusHours(2)
        played(a, d0.plusDays(1))
        played(a, d0.plusDays(2))

        // Los dos partidos limpian la amarilla; la revocada no se llevó ninguno.
        val active = service().active(a)
        assertEquals(listOf(red.id), active.map { it.card.id })
        assertEquals(0, active.single().progress)
        assertEquals(4, active.single().goal)
        assertEquals("Fútbol 5", active.single().card.matchFormat)
        assertEquals(d0.plusHours(2), active.single().card.matchScheduledAt)

        played(a, d0.plusDays(3))
        assertEquals(1, service().active(a).single().progress)
        assertTrue(yellow.id !in service().active(a).map { it.card.id })
    }

    @Test
    fun active_pone_la_mas_antigua_primero_y_sin_tarjetas_no_consulta_partidos() {
        val d0 = launch.plusDays(1)
        val later = cardRepo.seed(a, CardReason.LATE_WITHDRAW, countsFrom = d0.plusDays(2))
        val older = cardRepo.seed(a, CardReason.NO_SHOW, countsFrom = d0)
        assertEquals(listOf(older.id, later.id), service().active(a).map { it.card.id })

        assertTrue(service().active(b).isEmpty())
        assertEquals(listOf(a), badgeRepo.verifiedQueries)
    }

    @Test
    fun con_pruebas_una_amarilla_se_limpia_con_un_partido() {
        val d0 = launch.plusDays(1)
        cardRepo.seed(a, CardReason.LATE_CANCEL, countsFrom = d0)
        played(a, d0.plusDays(1))
        assertTrue(service(rules = GameRules.TESTING).active(a).isEmpty())
        assertEquals(1, service().active(a).single().progress)
    }

    @Test
    fun activeColors_solo_consulta_partidos_de_quien_tiene_tarjetas() {
        val d0 = launch.plusDays(1)
        cardRepo.seed(a, CardReason.NO_SHOW, countsFrom = d0)
        cardRepo.seed(a, CardReason.LATE_CANCEL, countsFrom = d0.plusHours(1))
        // b tuvo una amarilla y ya la limpió; c solo tiene una revocada; organizer, nada.
        cardRepo.seed(b, CardReason.LATE_WITHDRAW, countsFrom = d0)
        played(b, d0.plusDays(1))
        played(b, d0.plusDays(2))
        cardRepo.seed(c, CardReason.NO_SHOW, countsFrom = d0, revokedAt = d0.plusHours(1))

        val colors = service().activeColors(listOf(a, b, c, organizer))

        assertEquals(mapOf(a to listOf(CardColor.RED, CardColor.YELLOW)), colors)
        assertEquals(listOf(setOf(a, b, c, organizer)), cardRepo.activeForCalls)
        assertEquals(setOf(a, b), badgeRepo.verifiedQueries.toSet())
        assertEquals(2, badgeRepo.verifiedQueries.size)
    }

    @Test
    fun activeColors_sin_jugadores_no_consulta_nada() {
        assertEquals(emptyMap(), service().activeColors(emptyList()))
        assertTrue(cardRepo.activeForCalls.isEmpty())
    }

    @Test
    fun markSeen_ignora_ids_ajenos_y_mal_formados() {
        val d0 = launch.plusDays(1)
        val mine = cardRepo.seed(a, CardReason.LATE_CANCEL, countsFrom = d0)
        val theirs = cardRepo.seed(b, CardReason.NO_SHOW, countsFrom = d0)

        val marked = service().markSeen(a, listOf(mine.id.toString(), theirs.id.toString(), "no-es-uuid", ""))

        assertEquals(1, marked)
        assertEquals(now, cardRepo.of(a).single().seenAt)
        assertEquals(null, cardRepo.of(b).single().seenAt)
        // Ya vista: no cuenta otra vez. Solo basura: no llega al repositorio.
        assertEquals(0, service().markSeen(a, listOf(mine.id.toString())))
        assertEquals(0, service().markSeen(a, listOf("basura")))
    }

    // --- Robustez ---

    @Test
    fun un_fallo_del_repositorio_en_un_hook_no_lanza() {
        cardRepo.broken = true
        service().onLateCancel(organizer, match)
        service().onLateWithdraw(a, match)
        service().onAbsencesDeclared(match, start, setOf(b))
        service().onOrganizerNoShow(match, organizer, start)
        assertTrue(cardRepo.rows.isEmpty())
    }

    @Test
    fun no_card_hooks_no_hace_nada() {
        NoCardHooks.onLateCancel(organizer, match)
        NoCardHooks.onLateWithdraw(a, match)
        NoCardHooks.onAbsencesDeclared(match, start, setOf(b))
        NoCardHooks.onOrganizerNoShow(match, organizer, start)
        assertTrue(cardRepo.rows.isEmpty())
    }
}
