package com.eldraft.domain.season

import com.eldraft.data.models.Quest
import com.eldraft.data.models.Season
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuestViewTest {

    @Test
    fun el_catalogo_replica_al_backend() {
        val expected = listOf(
            Triple("play_1", QuestTier.EASY, 1), Triple("early_1", QuestTier.EASY, 1),
            Triple("play_2", QuestTier.MEDIUM, 2), Triple("new_venue_1", QuestTier.MEDIUM, 1),
            Triple("fair_play_1", QuestTier.MEDIUM, 1), Triple("play_3", QuestTier.HARD, 3),
            Triple("early_2", QuestTier.HARD, 2), Triple("fair_play_2", QuestTier.HARD, 2),
            Triple("new_venue_2", QuestTier.HARD, 2),
        )
        val known = QuestKey.entries.filter { it != QuestKey.UNKNOWN }
        assertEquals(expected, known.map { Triple(it.key, it.tier, it.goal) })
        for (k in known) assertEquals(k, QuestKey.fromKey(k.key))
        assertEquals(QuestKey.UNKNOWN, QuestKey.fromKey("score_3"))
        assertEquals(listOf(5, 10, 15), listOf(QuestTier.EASY, QuestTier.MEDIUM, QuestTier.HARD).map { it.points })
        assertEquals(QuestTier.MEDIUM, QuestTier.fromKey("medium"))
        assertEquals(QuestTier.UNKNOWN, QuestTier.fromKey("epic"))
        assertEquals(QuestFamily.NEW_VENUE, QuestKey.NEW_VENUE_2.family)
        assertEquals(QuestFamily.FAIR_PLAY, QuestKey.FAIR_PLAY_1.family)
    }

    @Test
    fun reto_abierto_con_avance_parcial() {
        val view = QuestView.of(Quest(slot = "hard", key = "fair_play_2", goal = 2, progress = 1, points = 15))
        assertEquals(QuestKey.FAIR_PLAY_2, view.key)
        assertEquals(QuestTier.HARD, view.tier)
        assertEquals(QuestFamily.FAIR_PLAY, view.family)
        assertFalse(view.completed)
        assertEquals(0.5f, view.fraction)
        assertEquals(1, view.remaining)
        assertEquals(15, view.points)
    }

    @Test
    fun reto_completo_llena_la_barra_aunque_el_avance_venga_corto() {
        val view = QuestView.of(
            Quest(slot = "medium", key = "play_2", goal = 2, progress = 1, points = 10, completedAt = "2026-12-01T10:51:58"),
        )
        assertTrue(view.completed)
        assertEquals(2, view.progress)
        assertEquals(1f, view.fraction)
        assertEquals(0, view.remaining)
    }

    @Test
    fun avance_se_acota_a_la_meta() {
        assertEquals(3, QuestView.of(Quest(slot = "hard", key = "play_3", goal = 3, progress = 5, points = 15)).progress)
        assertEquals(0, QuestView.of(Quest(slot = "hard", key = "play_3", goal = 3, progress = -1, points = 15)).progress)
    }

    @Test
    fun campos_ausentes_caen_en_el_catalogo() {
        val view = QuestView.of(Quest(key = "early_2"))
        assertEquals(QuestTier.HARD, view.tier)
        assertEquals(2, view.goal)
        assertEquals(15, view.points)
        assertEquals(0f, view.fraction)
    }

    @Test
    fun reto_desconocido_se_conserva_generico() {
        val view = QuestView.of(Quest(slot = "easy", key = "score_1", goal = 1, progress = 1, points = 5))
        assertEquals(QuestKey.UNKNOWN, view.key)
        assertEquals(QuestFamily.UNKNOWN, view.family)
        assertEquals(QuestTier.EASY, view.tier)
        assertEquals(1f, view.fraction)
    }

    @Test
    fun tarjeta_de_retos_ordena_por_nivel_y_suma_puntos() {
        val season = Season(
            today = "2026-12-03",
            weekEnd = "2026-12-06",
            quests = listOf(
                Quest(slot = "hard", key = "fair_play_2", goal = 2, progress = 1, points = 15),
                Quest(slot = "easy", key = "early_1", goal = 1, progress = 1, points = 5, completedAt = "2026-12-01T10:51:58"),
                Quest(slot = "medium", key = "play_2", goal = 2, progress = 2, points = 10, completedAt = "2026-12-01T10:51:58"),
            ),
        )
        val card = SeasonQuestsView.of(season)
        assertNotNull(card)
        assertEquals(listOf(QuestTier.EASY, QuestTier.MEDIUM, QuestTier.HARD), card.quests.map { it.tier })
        assertEquals(15, card.earnedPoints)
        assertEquals(30, card.totalPoints)
        assertEquals(2, card.completedCount)
        assertFalse(card.allCompleted)
        // Miércoles a domingo: quedan 4 días contando hoy, igual que la racha.
        assertEquals(4, card.daysLeft)
        assertEquals(StreakView.of(season).daysLeft, card.daysLeft)
    }

    @Test
    fun tarjeta_con_los_tres_completos() {
        val done = "2026-12-01T10:51:58"
        val card = SeasonQuestsView.of(
            Season(
                quests = listOf(
                    Quest(slot = "easy", key = "play_1", goal = 1, progress = 1, points = 5, completedAt = done),
                    Quest(slot = "medium", key = "new_venue_1", goal = 1, progress = 1, points = 10, completedAt = done),
                    Quest(slot = "hard", key = "early_2", goal = 2, progress = 2, points = 15, completedAt = done),
                ),
            ),
        )!!
        assertTrue(card.allCompleted)
        assertEquals(30, card.earnedPoints)
        assertNull(card.daysLeft)
    }

    @Test
    fun temporada_sin_retos_no_pinta_la_tarjeta() {
        assertNull(SeasonQuestsView.of(Season()))
    }
}
