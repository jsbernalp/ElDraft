package com.eldraft.domain.season

import com.eldraft.core.network.eldraftJson
import com.eldraft.data.models.PlayerCard
import com.eldraft.data.models.PlayerProfile
import com.eldraft.data.models.PostulantSummary
import com.eldraft.data.models.Season
import com.eldraft.data.models.SeasonDiscipline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardsViewTest {

    private fun card(
        id: String,
        color: String = "yellow",
        reason: String = "late_withdraw",
        issuedAt: String? = "2026-12-12T18:31:04",
        progress: Int = 0,
        goal: Int = 2,
        seen: Boolean = false,
        matchScheduledAt: String? = "2026-12-12T19:00:00",
    ) = PlayerCard(
        id = id,
        color = color,
        reason = reason,
        convocatoryId = "c-$id",
        format = "Fútbol 5",
        matchScheduledAt = matchScheduledAt,
        issuedAt = issuedAt,
        progress = progress,
        goal = goal,
        seen = seen,
    )

    private fun season(vararg cards: PlayerCard) = Season(discipline = SeasonDiscipline(cards.toList()))

    // --- claves ---

    @Test
    fun las_claves_conocidas_se_leen_y_las_desconocidas_son_null() {
        assertEquals(CardColor.RED, CardColor.fromKey("red"))
        assertEquals(CardColor.YELLOW, CardColor.fromKey("yellow"))
        assertNull(CardColor.fromKey("blue"))
        assertNull(CardColor.fromKey(null))
        assertEquals(CardReason.ORGANIZER_NO_SHOW, CardReason.fromKey("organizer_no_show"))
        assertNull(CardReason.fromKey("fight"))
    }

    @Test
    fun la_disciplina_descarta_tarjetas_de_color_o_motivo_desconocido() {
        val view = assertNotNull(
            DisciplineView.of(
                season(
                    card("a"),
                    card("b", color = "blue"),
                    card("c", reason = "fight"),
                    card("d", color = "red", reason = "no_show"),
                ),
            ),
        )
        assertEquals(listOf("a", "d"), view.cards.map { it.id })
        assertEquals(listOf(CardColor.YELLOW, CardColor.RED), view.cards.map { it.color })
        // Las desconocidas tampoco entran en el aviso.
        assertEquals(listOf("a", "d"), view.notice?.ids)
    }

    // --- vista de una tarjeta ---

    @Test
    fun remaining_es_lo_que_falta_y_nunca_negativo() {
        assertEquals(1, CardView.of(card("a", progress = 1, goal = 2))?.remaining)
        assertEquals(2, CardView.of(card("a", progress = 0, goal = 2))?.remaining)
        val over = assertNotNull(CardView.of(card("a", progress = 5, goal = 2)))
        assertEquals(0, over.remaining)
        assertEquals(2, over.progress)
    }

    @Test
    fun la_fecha_del_partido_es_el_dia_y_null_si_no_se_conoce() {
        assertEquals("2026-12-12", CardView.of(card("a"))?.matchDate)
        assertNull(CardView.of(card("a", matchScheduledAt = null))?.matchDate)
        assertNull(CardView.of(card("a", matchScheduledAt = "mañana"))?.matchDate)
        assertEquals("Fútbol 5", CardView.of(card("a"))?.format)
    }

    // --- aviso ---

    @Test
    fun el_aviso_gana_la_roja_aunque_haya_amarillas_mas_nuevas() {
        val view = assertNotNull(
            DisciplineView.of(
                season(
                    card("r", color = "red", reason = "no_show", issuedAt = "2026-12-10T10:00:00"),
                    card("y", color = "yellow", reason = "late_cancel", issuedAt = "2026-12-12T10:00:00"),
                ),
            ),
        )
        val notice = assertNotNull(view.notice)
        assertEquals(CardColor.RED, notice.color)
        assertEquals(CardReason.NO_SHOW, notice.reason)
        assertEquals(listOf("r", "y"), notice.ids)
    }

    @Test
    fun el_motivo_del_aviso_es_el_de_la_mas_reciente_de_ese_color() {
        val notice = assertNotNull(
            DisciplineView.of(
                season(
                    card("y1", reason = "late_withdraw", issuedAt = "2026-12-01T10:00:00"),
                    card("y2", reason = "late_cancel", issuedAt = "2026-12-05T10:00:00"),
                    card("y3", reason = "late_withdraw", issuedAt = null),
                ),
            )?.notice,
        )
        assertEquals(CardColor.YELLOW, notice.color)
        assertEquals(CardReason.LATE_CANCEL, notice.reason)
    }

    @Test
    fun una_roja_ya_vista_no_vuelve_a_avisar_y_las_amarillas_nuevas_si() {
        val notice = assertNotNull(
            DisciplineView.of(
                season(
                    card("r", color = "red", reason = "no_show", seen = true, issuedAt = "2026-12-12T10:00:00"),
                    card("y", reason = "late_withdraw", issuedAt = "2026-12-01T10:00:00"),
                ),
            )?.notice,
        )
        assertEquals(CardColor.YELLOW, notice.color)
        assertEquals(CardReason.LATE_WITHDRAW, notice.reason)
        assertEquals(listOf("y"), notice.ids)
    }

    @Test
    fun pendingNotice_sin_cerrados_es_el_aviso_actual() {
        val view = assertNotNull(DisciplineView.of(season(card("y"), card("r", color = "red", reason = "no_show"))))
        assertEquals(view.notice, view.pendingNotice(emptySet()))
    }

    @Test
    fun pendingNotice_con_todos_cerrados_es_null() {
        val view = assertNotNull(DisciplineView.of(season(card("y"), card("r", color = "red", reason = "no_show"))))
        assertNull(view.pendingNotice(setOf("y", "r")))
    }

    @Test
    fun pendingNotice_tras_cerrar_una_amarilla_y_llegar_una_roja_trae_solo_la_nueva() {
        val view = assertNotNull(
            DisciplineView.of(season(card("y"), card("r", color = "red", reason = "no_show"))),
        )
        val notice = assertNotNull(view.pendingNotice(setOf("y")))
        assertEquals(CardColor.RED, notice.color)
        assertEquals(CardReason.NO_SHOW, notice.reason)
        assertEquals(listOf("r"), notice.ids)
    }

    @Test
    fun pendingNotice_ignora_cerrados_que_ya_no_existen() {
        val view = assertNotNull(DisciplineView.of(season(card("y"))))
        assertEquals(view.notice, view.pendingNotice(setOf("fantasma")))
    }

    @Test
    fun sin_tarjetas_sin_ver_no_hay_aviso() {
        val view = assertNotNull(DisciplineView.of(season(card("a", seen = true), card("b", color = "red", reason = "no_show", seen = true))))
        assertEquals(2, view.cards.size)
        assertNull(view.notice)
    }

    @Test
    fun disciplina_vacia_no_avisa_y_esta_vacia() {
        val view = assertNotNull(DisciplineView.of(season()))
        assertTrue(view.isEmpty)
        assertNull(view.notice)
    }

    @Test
    fun sin_bloque_de_disciplina_no_hay_vista() {
        assertNull(DisciplineView.of(Season()))
    }

    // --- conteo ---

    @Test
    fun el_conteo_separa_por_color_e_ignora_desconocidos() {
        assertEquals(CardTally(yellow = 2, red = 1), CardTally.of(listOf("red", "yellow", "blue", "yellow")))
        assertFalse(CardTally.of(listOf("yellow")).isEmpty)
        assertTrue(CardTally.of(emptyList()).isEmpty)
        assertTrue(CardTally.of(listOf("green")).isEmpty)
    }

    // --- decodificación ---

    @Test
    fun un_backend_sin_tarjetas_decodifica_y_no_hay_disciplina() {
        val season = eldraftJson.decodeFromString<Season>("""{"totalPoints":10,"badgesTotal":9}""")
        assertNull(season.discipline)
        assertNull(DisciplineView.of(season))

        val nullDiscipline = eldraftJson.decodeFromString<Season>("""{"totalPoints":10,"discipline":null}""")
        assertNull(DisciplineView.of(nullDiscipline))

        val profile = eldraftJson.decodeFromString<PlayerProfile>(
            """{"userId":"u1","positionPrimary":"Arquero","dominantFoot":"Derecho"}""",
        )
        assertEquals(emptyList(), profile.cards)
        assertTrue(CardTally.of(profile.cards).isEmpty)

        val postulant = eldraftJson.decodeFromString<PostulantSummary>("""{"userId":"u1","name":"Ana"}""")
        assertEquals(emptyList(), postulant.cards)
    }

    @Test
    fun un_backend_con_tarjetas_decodifica_los_campos_nuevos() {
        val json = """
            {"totalPoints":10,"discipline":{"cards":[
              {"id":"k1","color":"yellow","reason":"late_withdraw","convocatoryId":"c1","format":"Fútbol 5",
               "matchScheduledAt":"2026-12-12T19:00:00","issuedAt":"2026-12-12T18:31:04","progress":1,"goal":2,"seen":false},
              {"id":"k2","color":"red","reason":"organizer_no_show","convocatoryId":"c2","format":null,
               "matchScheduledAt":null,"issuedAt":"2026-12-13T09:00:00","progress":0,"goal":3,"seen":true,"extra":1}
            ]}}
        """.trimIndent()
        val season = eldraftJson.decodeFromString<Season>(json)
        val view = assertNotNull(DisciplineView.of(season))
        assertEquals(listOf("k1", "k2"), view.cards.map { it.id })
        val first = view.cards[0]
        assertEquals(CardReason.LATE_WITHDRAW, first.reason)
        assertEquals(1, first.remaining)
        assertEquals("2026-12-12", first.matchDate)
        val second = view.cards[1]
        assertEquals(CardColor.RED, second.color)
        assertNull(second.format)
        assertNull(second.matchDate)
        assertEquals(3, second.remaining)
        // Solo la amarilla está sin ver: el aviso es amarillo y solo la incluye a ella.
        assertEquals(CardNotice(CardColor.YELLOW, CardReason.LATE_WITHDRAW, listOf("k1")), view.notice)

        val profile = eldraftJson.decodeFromString<PlayerProfile>(
            """{"userId":"u1","positionPrimary":"Arquero","dominantFoot":"Derecho","cards":["red","yellow"]}""",
        )
        assertEquals(CardTally(yellow = 1, red = 1), CardTally.of(profile.cards))

        val postulant = eldraftJson.decodeFromString<PostulantSummary>("""{"userId":"u1","name":"Ana","cards":["yellow"]}""")
        assertEquals(listOf("yellow"), postulant.cards)
    }
}
