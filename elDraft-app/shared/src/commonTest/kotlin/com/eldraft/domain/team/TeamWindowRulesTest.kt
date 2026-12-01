package com.eldraft.domain.team

import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.GameRules
import com.eldraft.domain.rules.TESTING_RULES
import kotlinx.datetime.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ventana del equipo con el perfil de pruebas: opciones 1/2/5/10 y cierre 2 min antes. */
class TeamWindowRulesTest {
    private val now = LocalDateTime(2026, 6, 10, 12, 0)

    @AfterTest
    fun tearDown() = ActiveGameRules.reset()

    private fun enabled(scheduledAt: LocalDateTime, rules: GameRules = TESTING_RULES) =
        TeamWindow.options(scheduledAt, now, rules).filter { it.enabled }.map { it.minutes }

    @Test
    fun ofrece_las_cuatro_opciones_de_pruebas() {
        val options = TeamWindow.options(LocalDateTime(2026, 6, 10, 13, 0), now, TESTING_RULES)
        assertEquals(listOf(1, 2, 5, 10), options.map { it.minutes })
        assertTrue(options.all { it.enabled })
    }

    @Test
    fun un_partido_a_cinco_minutos_admite_ventanas_de_uno_y_dos() {
        assertEquals(listOf(1, 2), enabled(LocalDateTime(2026, 6, 10, 12, 5)))
    }

    @Test
    fun con_tres_minutos_solo_cabe_la_de_uno_y_con_dos_ninguna() {
        assertEquals(listOf(1), enabled(LocalDateTime(2026, 6, 10, 12, 3)))
        assertEquals(emptyList(), enabled(LocalDateTime(2026, 6, 10, 12, 2)))
    }

    @Test
    fun isValid_usa_las_opciones_de_las_reglas() {
        val at = LocalDateTime(2026, 6, 10, 12, 5)
        assertTrue(TeamWindow.isValid(2, at, now, TESTING_RULES))
        assertFalse(TeamWindow.isValid(30, at, now, TESTING_RULES))
        assertFalse(TeamWindow.isValid(1, at, now, GameRules.PRODUCTION))
    }

    @Test
    fun la_firma_vieja_sigue_las_reglas_vigentes_tras_la_sync() {
        val at = LocalDateTime(2026, 6, 10, 12, 5)
        assertEquals(listOf(30, 60, 120, 360), TeamWindow.options(at, now).map { it.minutes })
        ActiveGameRules.update(TESTING_RULES)
        assertEquals(listOf(1, 2, 5, 10), TeamWindow.options(at, now).map { it.minutes })
        assertTrue(TeamWindow.isValid(1, at, now))
    }
}
