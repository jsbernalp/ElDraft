package com.eldraft.domain.season

import com.eldraft.data.models.Season
import com.eldraft.data.models.SeasonStreak
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreakViewTest {

    private fun streak(current: Int, best: Int = current, freezes: Int = 1, played: Boolean = false) =
        SeasonStreak(
            current = current,
            best = best,
            freezes = freezes,
            maxFreezes = 2,
            weeksPerFreeze = 4,
            thisWeekPlayed = played,
        )

    @Test
    fun racha_visible_suma_la_semana_si_ya_jugo() {
        assertEquals(4, StreakView.of(streak(3, played = true)).streak)
        assertEquals(3, StreakView.of(streak(3, played = false)).streak)
        assertEquals(1, StreakView.of(streak(0, played = true)).streak)
    }

    @Test
    fun ya_jugo_esta_asegurada() {
        val view = StreakView.of(streak(2, played = true))
        assertEquals(StreakStatus.SECURED, view.status)
        assertTrue(view.thisWeekPlayed)
        assertEquals(StreakStatus.SECURED, StreakView.of(streak(0, freezes = 0, played = true)).status)
    }

    @Test
    fun en_peligro_con_y_sin_comodin() {
        assertEquals(StreakStatus.AT_RISK_COVERED, StreakView.of(streak(2, freezes = 1)).status)
        assertEquals(StreakStatus.AT_RISK, StreakView.of(streak(2, freezes = 0)).status)
    }

    @Test
    fun sin_racha_y_sin_jugar_toca_empezar() {
        assertEquals(StreakStatus.START, StreakView.of(streak(0, best = 5, freezes = 0)).status)
        assertEquals(StreakStatus.START, StreakView.of(SeasonStreak()).status)
    }

    @Test
    fun partidos_para_el_proximo_comodin() {
        assertEquals(0, StreakView.of(streak(3, played = true)).playsToNextFreeze)
        assertEquals(1, StreakView.of(streak(3, played = false)).playsToNextFreeze)
        assertEquals(4, StreakView.of(streak(4, played = false)).playsToNextFreeze)
        assertEquals(3, StreakView.of(streak(4, played = true)).playsToNextFreeze)
        assertEquals(4, StreakView.of(streak(0, freezes = 0)).playsToNextFreeze)
        assertNull(StreakView.of(streak(3, freezes = 2, played = true)).playsToNextFreeze)
    }

    @Test
    fun record_nunca_menor_que_la_racha_visible() {
        // best viene de semanas cerradas: con 3 cerradas y esta jugada ya son 4.
        assertEquals(4, StreakView.of(streak(3, best = 3, played = true)).best)
        assertEquals(9, StreakView.of(streak(3, best = 9, played = true)).best)
    }

    @Test
    fun dias_que_quedan_cuentan_hoy() {
        fun daysOn(today: String) =
            StreakView.of(Season(today = today, weekEnd = "2026-12-06", streak = streak(1))).daysLeft
        assertEquals(7, daysOn("2026-11-30")) // lunes
        assertEquals(3, daysOn("2026-12-04")) // viernes
        assertEquals(1, daysOn("2026-12-06")) // domingo
    }

    @Test
    fun sin_fechas_o_con_fechas_rotas_no_hay_dias() {
        assertNull(StreakView.of(streak(1)).daysLeft)
        assertNull(StreakView.of(Season(today = "hoy", weekEnd = "2026-12-06")).daysLeft)
        assertFalse(StreakView.of(Season()).thisWeekPlayed)
    }
}
