package com.eldraft.backend.service

import com.eldraft.backend.repository.CardRecord
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class CardRulesTest {

    private val player = UUID.randomUUID()
    private val t0 = LocalDateTime.of(2026, 12, 1, 19, 0)
    private val p = GameRules.PRODUCTION

    private fun card(
        reason: CardReason,
        countsFrom: LocalDateTime,
        issuedAt: LocalDateTime = countsFrom,
        revokedAt: LocalDateTime? = null,
    ) = CardRecord(UUID.randomUUID(), player, reason, UUID.randomUUID(), issuedAt, countsFrom, revokedAt)

    private fun match(at: LocalDateTime) = VerifiedMatch(
        convocatoryId = UUID.randomUUID(),
        scheduledAt = at,
        firstScanAt = at,
        isOrganizer = false,
        ambiente = "Competitivo",
        lat = 4.65,
        lng = -74.05,
    )

    /** [n] partidos, uno por día a partir de t0 + 1 día. */
    private fun matches(n: Int) = (1..n).map { match(t0.plusDays(it.toLong())) }

    @Test
    fun las_metas_son_dos_y_cuatro_en_produccion_y_uno_y_dos_en_pruebas() {
        assertEquals(2, CardRules.goal(CardColor.YELLOW, p))
        assertEquals(4, CardRules.goal(CardColor.RED, p))
        assertEquals(1, CardRules.goal(CardColor.YELLOW, GameRules.TESTING))
        assertEquals(2, CardRules.goal(CardColor.RED, GameRules.TESTING))
    }

    @Test
    fun cada_motivo_tiene_su_color_y_su_clave() {
        assertEquals(CardColor.YELLOW, CardReason.LATE_CANCEL.color)
        assertEquals(CardColor.YELLOW, CardReason.LATE_WITHDRAW.color)
        assertEquals(CardColor.RED, CardReason.NO_SHOW.color)
        assertEquals(CardColor.RED, CardReason.ORGANIZER_NO_SHOW.color)
        CardReason.entries.forEach { assertEquals(it, CardReason.fromKey(it.key)) }
        assertEquals(null, CardReason.fromKey("blue"))
        CardReason.entries.forEach { assertEquals(true, it.key.length <= 20, it.key) } // cabe en varchar(20)
    }

    @Test
    fun la_amarilla_se_limpia_con_el_segundo_partido() {
        val yellow = card(CardReason.LATE_CANCEL, t0)
        val ms = matches(2)

        val afterOne = CardRules.standings(listOf(yellow), ms.take(1), p).single()
        assertEquals(1, afterOne.progress)
        assertEquals(2, afterOne.goal)
        assertEquals(null, afterOne.clearedBy)

        val afterTwo = CardRules.standings(listOf(yellow), ms, p).single()
        assertEquals(2, afterTwo.progress)
        assertEquals(ms[1].convocatoryId, afterTwo.clearedBy)
    }

    @Test
    fun la_roja_se_limpia_con_el_cuarto_partido() {
        val red = card(CardReason.NO_SHOW, t0)
        val ms = matches(4)

        val afterThree = CardRules.standings(listOf(red), ms.take(3), p).single()
        assertEquals(3, afterThree.progress)
        assertEquals(4, afterThree.goal)
        assertEquals(null, afterThree.clearedBy)

        assertEquals(ms[3].convocatoryId, CardRules.standings(listOf(red), ms, p).single().clearedBy)
    }

    @Test
    fun un_partido_que_empieza_en_counts_from_o_antes_no_cuenta() {
        val red = card(CardReason.NO_SHOW, t0)
        // El propio partido de la roja (inicio = counts_from) y uno anterior.
        val standing = CardRules.standings(listOf(red), listOf(match(t0), match(t0.minusHours(3))), p).single()
        assertEquals(0, standing.progress)
        assertEquals(null, standing.clearedBy)

        // Un segundo después sí cuenta.
        assertEquals(1, CardRules.standings(listOf(red), listOf(match(t0.plusSeconds(1))), p).single().progress)
    }

    @Test
    fun dos_amarillas_piden_cuatro_partidos() {
        val first = card(CardReason.LATE_CANCEL, t0)
        val second = card(CardReason.LATE_WITHDRAW, t0.plusHours(1))
        val ms = matches(4)

        val afterThree = CardRules.standings(listOf(second, first), ms.take(3), p)
        assertEquals(listOf(first.id, second.id), afterThree.map { it.card.id })
        assertEquals(ms[1].convocatoryId, afterThree[0].clearedBy)
        assertEquals(1, afterThree[1].progress)
        assertEquals(null, afterThree[1].clearedBy)

        val afterFour = CardRules.standings(listOf(first, second), ms, p)
        assertEquals(ms[3].convocatoryId, afterFour[1].clearedBy)
    }

    @Test
    fun amarilla_y_roja_piden_dos_mas_cuatro() {
        val yellow = card(CardReason.LATE_WITHDRAW, t0)
        val red = card(CardReason.NO_SHOW, t0.plusHours(2))
        val ms = matches(6)

        val afterFive = CardRules.standings(listOf(yellow, red), ms.take(5), p)
        assertEquals(ms[1].convocatoryId, afterFive[0].clearedBy)
        assertEquals(3, afterFive[1].progress)
        assertEquals(null, afterFive[1].clearedBy)

        assertEquals(ms[5].convocatoryId, CardRules.standings(listOf(yellow, red), ms, p)[1].clearedBy)
    }

    @Test
    fun una_revocada_no_consume_partidos_ni_aparece() {
        val revoked = card(CardReason.NO_SHOW, t0, revokedAt = t0.plusHours(5))
        val yellow = card(CardReason.LATE_CANCEL, t0.plusHours(1))
        val ms = matches(2)

        val standings = CardRules.standings(listOf(revoked, yellow), ms, p)
        assertEquals(listOf(yellow.id), standings.map { it.card.id })
        assertEquals(ms[1].convocatoryId, standings.single().clearedBy)
    }

    @Test
    fun la_fila_va_por_counts_from_y_no_por_emision() {
        // Roja declarada al día siguiente (cuenta desde el inicio, t0) y amarilla
        // emitida antes pero que cuenta desde más tarde: la roja va primero.
        val red = card(CardReason.NO_SHOW, countsFrom = t0, issuedAt = t0.plusDays(1))
        val yellow = card(CardReason.LATE_CANCEL, countsFrom = t0.plusHours(12))
        val standings = CardRules.standings(listOf(yellow, red), matches(1), p)
        assertEquals(listOf(red.id, yellow.id), standings.map { it.card.id })
        assertEquals(listOf(1, 0), standings.map { it.progress })
    }

    @Test
    fun un_partido_que_ninguna_tarjeta_pendiente_puede_tomar_se_pierde() {
        val yellow = card(CardReason.LATE_CANCEL, t0)
        val red = card(CardReason.NO_SHOW, t0.plusDays(10))
        // Días 1 y 2 limpian la amarilla; el día 3 es anterior a la roja y no cuenta para nadie.
        val ms = matches(3) + match(t0.plusDays(11))
        val standings = CardRules.standings(listOf(yellow, red), ms.reversed(), p)
        assertEquals(ms[1].convocatoryId, standings[0].clearedBy)
        assertEquals(1, standings[1].progress)
    }

    @Test
    fun con_pruebas_la_amarilla_pide_uno_y_la_roja_dos() {
        val t = GameRules.TESTING
        val yellow = card(CardReason.LATE_CANCEL, t0)
        val red = card(CardReason.ORGANIZER_NO_SHOW, t0.plusHours(1))
        val ms = matches(3)

        val standings = CardRules.standings(listOf(yellow, red), ms, t)
        assertEquals(listOf(1, 2), standings.map { it.goal })
        assertEquals(ms[0].convocatoryId, standings[0].clearedBy)
        assertEquals(ms[2].convocatoryId, standings[1].clearedBy)
    }
}
