package com.eldraft.backend.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StreakRulesTest {

    @Test
    fun jugar_sube_racha_y_record() {
        val step = StreakRules.next(StreakState(current = 2, best = 2, freezes = 1), played = true)!!
        assertEquals(StreakOutcome.PLAYED, step.outcome)
        assertEquals(StreakState(current = 3, best = 3, freezes = 1), step.after)

        // Con un récord mayor, el récord se queda.
        val below = StreakRules.next(StreakState(current = 1, best = 9, freezes = 0), played = true)!!
        assertEquals(StreakState(current = 2, best = 9, freezes = 0), below.after)
    }

    @Test
    fun cuarta_semana_gana_comodin() {
        val step = StreakRules.next(StreakState(current = 3, best = 3, freezes = 0), played = true)!!
        assertEquals(StreakState(current = 4, best = 4, freezes = 1), step.after)
        // La octava también.
        val eighth = StreakRules.next(StreakState(current = 7, best = 7, freezes = 0), played = true)!!
        assertEquals(1, eighth.after.freezes)
        // La quinta no.
        val fifth = StreakRules.next(StreakState(current = 4, best = 4, freezes = 1), played = true)!!
        assertEquals(1, fifth.after.freezes)
    }

    @Test
    fun comodines_no_pasan_de_2() {
        val step = StreakRules.next(StreakState(current = 7, best = 7, freezes = 2), played = true)!!
        assertEquals(2, step.after.freezes)
        assertEquals(8, step.after.current)
    }

    @Test
    fun sin_jugar_con_comodin_lo_gasta_y_conserva_racha() {
        val step = StreakRules.next(StreakState(current = 5, best = 6, freezes = 2), played = false)!!
        assertEquals(StreakOutcome.FROZEN, step.outcome)
        assertEquals(StreakState(current = 5, best = 6, freezes = 1), step.after)
    }

    @Test
    fun sin_jugar_sin_comodin_rompe() {
        val step = StreakRules.next(StreakState(current = 5, best = 6, freezes = 0), played = false)!!
        assertEquals(StreakOutcome.BROKEN, step.outcome)
        assertEquals(StreakState(current = 0, best = 6, freezes = 0), step.after)
    }

    @Test
    fun semana_congelada_no_suma() {
        // Racha 3 congelada: sigue en 3, y por eso no se gana el comodín de la 4.ª.
        val frozen = StreakRules.next(StreakState(current = 3, best = 3, freezes = 1), played = false)!!
        assertEquals(StreakState(current = 3, best = 3, freezes = 0), frozen.after)
    }

    @Test
    fun racha_0_sin_jugar_no_cambia_nada() {
        assertNull(StreakRules.next(StreakState(current = 0, best = 4, freezes = 1), played = false))
        assertNull(StreakRules.next(StreakState(current = 0, best = 0, freezes = 0), played = false))
    }
}
