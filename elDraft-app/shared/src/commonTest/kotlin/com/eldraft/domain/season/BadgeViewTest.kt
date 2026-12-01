package com.eldraft.domain.season

import com.eldraft.data.models.Badge
import com.eldraft.data.models.MatchBadges
import com.eldraft.data.models.Season
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BadgeViewTest {

    private fun badge(
        key: String,
        goal: Int,
        progress: Int = 0,
        earnedAt: String? = null,
        seen: Boolean = false,
    ) = Badge(
        key = key,
        goal = goal,
        progress = progress,
        earned = earnedAt != null,
        earnedAt = earnedAt,
        convocatoryId = earnedAt?.let { "c-$key" },
        seen = seen,
    )

    @Test
    fun el_catalogo_tiene_las_9_claves_del_backend_con_sus_metas() {
        val expected = listOf(
            "debut" to 1, "salvavidas" to 1, "trotamundos" to 5, "recochero" to 10, "puntual" to 5,
            "muro" to 10, "organizador_de_hierro" to 10, "companero_de_oro" to 10, "madrugador" to 3,
        )
        assertEquals(expected, BadgeKey.catalog.map { it.key to it.goal })
        for (k in BadgeKey.catalog) assertEquals(k, BadgeKey.fromKey(k.key))
        assertEquals(BadgeKey.UNKNOWN, BadgeKey.fromKey("goleador"))
        assertEquals(BadgeKey.UNKNOWN, BadgeKey.fromKey(""))
        assertEquals(BadgeKey.UNKNOWN, BadgeKey.fromKey(null))
    }

    @Test
    fun parse_all_conserva_el_orden_y_descarta_desconocidas_y_repetidas() {
        assertEquals(
            listOf(BadgeKey.SALVAVIDAS, BadgeKey.DEBUT),
            BadgeKey.parseAll(listOf("salvavidas", "goleador", "debut", "salvavidas")),
        )
        assertTrue(BadgeKey.parseAll(emptyList()).isEmpty())
    }

    @Test
    fun ganadas_primero_por_fecha_y_luego_bloqueadas_por_avance() {
        val views = BadgeView.of(
            listOf(
                badge("debut", 1, earnedAt = "2026-12-01T10:51:58"),
                badge("salvavidas", 1, earnedAt = "2026-11-30T20:00:00"),
                badge("trotamundos", 5, progress = 2),
                badge("recochero", 10, progress = 9),
                badge("puntual", 5, progress = 2),
                badge("muro", 10),
            ),
        )
        assertEquals(
            listOf(
                BadgeKey.SALVAVIDAS, // ganada antes
                BadgeKey.DEBUT,
                BadgeKey.RECOCHERO, // 0,9
                BadgeKey.TROTAMUNDOS, // 0,4, empata con Puntual: orden del catálogo
                BadgeKey.PUNTUAL,
                BadgeKey.MURO,
            ),
            views.map { it.key },
        )
    }

    @Test
    fun fraccion_de_0_a_1_y_lo_que_falta() {
        val views = BadgeView.of(
            listOf(
                badge("recochero", 10, progress = 3),
                badge("debut", 1, earnedAt = "2026-12-01T10:51:58"),
                badge("trotamundos", 5, progress = 0),
            ),
        ).associateBy { it.key }
        assertEquals(0.3f, views.getValue(BadgeKey.RECOCHERO).fraction)
        assertEquals(7, views.getValue(BadgeKey.RECOCHERO).remaining)
        assertEquals(1f, views.getValue(BadgeKey.DEBUT).fraction)
        assertEquals(0, views.getValue(BadgeKey.DEBUT).remaining)
        assertEquals(0f, views.getValue(BadgeKey.TROTAMUNDOS).fraction)
    }

    @Test
    fun avance_fuera_de_rango_se_acota_y_ganada_vale_la_meta() {
        val over = BadgeView.of(badge("puntual", 5, progress = 8))!!
        assertEquals(5, over.progress)
        assertEquals(1f, over.fraction)
        assertEquals(0, BadgeView.of(badge("puntual", 5, progress = -2))!!.progress)
        val earned = BadgeView.of(badge("muro", 10, progress = 3, earnedAt = "2026-12-01T10:00:00"))!!
        assertEquals(10, earned.progress)
    }

    @Test
    fun meta_ausente_cae_en_la_del_catalogo() {
        val view = BadgeView.of(Badge(key = "madrugador", progress = 1))!!
        assertEquals(3, view.goal)
        assertEquals(1f / 3, view.fraction)
    }

    @Test
    fun desconocidas_y_repetidas_no_entran_en_la_rejilla() {
        val views = BadgeView.of(
            listOf(badge("goleador", 3), badge("debut", 1), badge("debut", 1, progress = 1)),
        )
        assertEquals(listOf(BadgeKey.DEBUT), views.map { it.key })
        assertNull(BadgeView.of(badge("goleador", 3)))
    }

    @Test
    fun is_new_solo_si_ganada_y_sin_ver() {
        assertTrue(BadgeView.of(badge("debut", 1, earnedAt = "2026-12-01T10:00:00"))!!.isNew)
        assertFalse(BadgeView.of(badge("debut", 1, earnedAt = "2026-12-01T10:00:00", seen = true))!!.isNew)
        assertFalse(BadgeView.of(badge("debut", 1, seen = false))!!.isNew)
    }

    @Test
    fun la_cola_de_celebracion_va_de_la_mas_antigua_a_la_mas_nueva() {
        val views = BadgeView.of(
            listOf(
                badge("debut", 1, earnedAt = "2026-12-01T10:51:58"),
                badge("salvavidas", 1, earnedAt = "2026-11-30T20:00:00"),
                badge("puntual", 5, earnedAt = "2026-11-29T08:00:00", seen = true),
                badge("muro", 10, progress = 4),
            ),
        )
        assertEquals(listOf(BadgeKey.SALVAVIDAS, BadgeKey.DEBUT), BadgeView.newOnes(views))
    }

    @Test
    fun fila_de_insignias_de_la_temporada() {
        val view = assertNotNull(SeasonBadgesView.of(
            Season(badgesEarned = 2, badgesTotal = 9, unseenBadges = listOf("debut", "goleador", "salvavidas")),
        ))
        assertEquals(2, view.earned)
        assertEquals(9, view.total)
        assertEquals(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS), view.unseen)
        assertTrue(view.hasUnseen)
    }

    @Test
    fun temporada_sin_datos_de_insignias_no_pinta_la_fila() {
        assertNull(SeasonBadgesView.of(Season()))
        assertNull(SeasonBadgesView.of(Season(badgesEarned = 3, badgesTotal = 0, unseenBadges = listOf("debut"))))
    }

    @Test
    fun ganadas_de_mas_se_acotan_al_total() {
        assertEquals(9, SeasonBadgesView.of(Season(badgesEarned = 12, badgesTotal = 9))?.earned)
        assertEquals(0, SeasonBadgesView.of(Season(badgesTotal = 9))?.earned)
    }

    @Test
    fun resumen_en_juego_es_proyeccion_y_no_se_celebra() {
        val view = MatchBadgesView.of(MatchBadges(status = "pending", keys = listOf("debut", "puntual")))
        assertNotNull(view)
        assertEquals(MatchBadgesStatus.PENDING, view.status)
        assertTrue(view.isProjection)
        assertEquals(listOf(BadgeKey.DEBUT, BadgeKey.PUNTUAL), view.keys)
        assertTrue(view.toCelebrate(listOf(BadgeKey.DEBUT)).isEmpty())
    }

    @Test
    fun resumen_ganadas_celebra_solo_las_que_siguen_sin_ver() {
        val view = MatchBadgesView.of(MatchBadges(status = "awarded", keys = listOf("salvavidas", "debut")))!!
        assertFalse(view.isProjection)
        assertEquals(listOf(BadgeKey.SALVAVIDAS), view.toCelebrate(listOf(BadgeKey.SALVAVIDAS, BadgeKey.MURO)))
        assertTrue(view.toCelebrate(emptyList()).isEmpty())
    }

    @Test
    fun resumen_sin_nada_que_mostrar_es_null() {
        assertNull(MatchBadgesView.of(null))
        assertNull(MatchBadgesView.of(MatchBadges(status = "awarded", keys = emptyList())))
        assertNull(MatchBadgesView.of(MatchBadges(status = "pending", keys = listOf("goleador"))))
        assertNull(MatchBadgesView.of(MatchBadges(status = "revisando", keys = listOf("debut"))))
        assertEquals(MatchBadgesStatus.UNKNOWN, MatchBadgesStatus.fromKey(null))
    }
}
