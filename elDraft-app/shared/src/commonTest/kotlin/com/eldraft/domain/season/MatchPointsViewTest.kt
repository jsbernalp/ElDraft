package com.eldraft.domain.season

import com.eldraft.data.models.MatchPointLine
import com.eldraft.data.models.MatchPoints
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MatchPointsViewTest {

    @Test
    fun sin_puntos_no_hay_vista() {
        assertNull(MatchPointsView.of(null))
    }

    @Test
    fun estado_desconocido_no_rompe() {
        val view = assertNotNull(
            MatchPointsView.of(
                MatchPoints(
                    status = "algo_nuevo",
                    lines = listOf(MatchPointLine("bonus_futuro", 5), MatchPointLine("attendance", 20)),
                    validatedCount = 6,
                    minAttendees = 4,
                ),
            ),
        )
        assertEquals(MatchPointsStatus.UNKNOWN, view.status)
        assertEquals(listOf(PointReason.UNKNOWN, PointReason.ATTENDANCE), view.lines.map { it.reason })
        assertEquals(25, view.total)
        assertFalse(view.isProjection)
        assertFalse(view.needsMorePlayers)
    }

    @Test
    fun pendiente_suma_proyeccion() {
        val view = assertNotNull(
            MatchPointsView.of(
                MatchPoints(
                    status = "pending",
                    lines = listOf(MatchPointLine("attendance", 20), MatchPointLine("early_arrival", 10)),
                    validatedCount = 5,
                    minAttendees = 4,
                ),
            ),
        )
        assertEquals(MatchPointsStatus.PENDING, view.status)
        assertTrue(view.isProjection)
        assertEquals(30, view.total)
        assertEquals(listOf(PointReason.ATTENDANCE, PointReason.EARLY_ARRIVAL), view.lines.map { it.reason })
        assertFalse(view.needsMorePlayers)
    }

    @Test
    fun faltan_asistentes() {
        val view = assertNotNull(
            MatchPointsView.of(MatchPoints(status = "pending", validatedCount = 1, minAttendees = 4)),
        )
        assertEquals(3, view.missingAttendees)
        assertTrue(view.needsMorePlayers)
        // Usa el mínimo del backend, no un 4 fijo.
        val six = assertNotNull(MatchPointsView.of(MatchPoints(status = "pending", validatedCount = 4, minAttendees = 6)))
        assertEquals(2, six.missingAttendees)
    }

    @Test
    fun liquidado_sin_suficientes_no_pide_mas_jugadores_ni_suma() {
        val view = assertNotNull(
            MatchPointsView.of(MatchPoints(status = "not_enough_players", validatedCount = 3, minAttendees = 4)),
        )
        assertEquals(MatchPointsStatus.NOT_ENOUGH_PLAYERS, view.status)
        assertEquals(0, view.total)
        assertEquals(1, view.missingAttendees)
        assertFalse(view.needsMorePlayers)
    }

    @Test
    fun otorgado_incluye_deportividad() {
        val view = assertNotNull(
            MatchPointsView.of(
                MatchPoints(
                    status = "awarded",
                    lines = listOf(MatchPointLine("organized", 15), MatchPointLine("sportsmanship", 10)),
                    validatedCount = 8,
                    minAttendees = 4,
                ),
            ),
        )
        assertEquals(MatchPointsStatus.AWARDED, view.status)
        assertEquals(listOf(PointReason.ORGANIZED, PointReason.SPORTSMANSHIP), view.lines.map { it.reason })
        assertEquals(25, view.total)
    }

    @Test
    fun claves_conocidas_y_desconocidas() {
        for (s in MatchPointsStatus.entries.filter { it != MatchPointsStatus.UNKNOWN }) {
            assertEquals(s, MatchPointsStatus.fromKey(s.key))
        }
        assertEquals(MatchPointsStatus.UNKNOWN, MatchPointsStatus.fromKey(""))
        assertEquals(MatchPointsStatus.UNKNOWN, MatchPointsStatus.fromKey(null))
        assertEquals(WeekMark.FROZEN, WeekMark.fromKey("frozen"))
        assertEquals(WeekMark.UNKNOWN, WeekMark.fromKey("lluvia"))
        assertEquals(PointReason.UNKNOWN, PointReason.fromKey(""))
    }

    @Test
    fun los_retos_se_reconocen_por_el_prefijo_quest() {
        assertEquals(PointReason.QUEST, PointReason.fromKey("quest_easy"))
        assertEquals(PointReason.QUEST, PointReason.fromKey("quest_medium"))
        assertEquals(PointReason.QUEST, PointReason.fromKey("quest_hard"))
        assertEquals(PointReason.QUEST, PointReason.fromKey("quest_legendary"))
        assertEquals(PointReason.UNKNOWN, PointReason.fromKey("quest_"))
        assertEquals(PointReason.UNKNOWN, PointReason.fromKey("quest"))
        assertEquals(PointReason.UNKNOWN, PointReason.fromKey(null))
        for (r in PointReason.entries.filter { it != PointReason.UNKNOWN && it != PointReason.QUEST }) {
            assertEquals(r, PointReason.fromKey(r.key))
        }
    }
}
