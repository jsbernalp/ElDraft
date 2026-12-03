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

    @Test
    fun llegar_a_4_con_2_comodines_no_pasa_de_2_pero_el_resto_de_la_ficha_sube() {
        val step = StreakRules.next(StreakState(current = 3, best = 3, freezes = 2), played = true)!!
        assertEquals(StreakState(current = 4, best = 4, freezes = 2), step.after)
    }

    @Test
    fun una_racha_rota_vuelve_a_empezar_en_1_y_no_toca_el_record() {
        val broken = StreakRules.next(StreakState(current = 6, best = 6, freezes = 0), played = false)!!
        val again = StreakRules.next(broken.after, played = true)!!
        assertEquals(StreakState(current = 1, best = 6, freezes = 0), again.after)
    }

    @Test
    fun jugar_con_la_racha_en_0_la_arranca_sin_gastar_comodin() {
        val step = StreakRules.next(StreakState(current = 0, best = 0, freezes = 1), played = true)!!
        assertEquals(StreakState(current = 1, best = 1, freezes = 1), step.after)
    }

    @Test
    fun un_comodin_se_gasta_por_semana_y_la_segunda_sin_jugar_rompe() {
        val first = StreakRules.next(StreakState(current = 5, best = 5, freezes = 1), played = false)!!
        assertEquals(StreakOutcome.FROZEN, first.outcome)
        val second = StreakRules.next(first.after, played = false)!!
        assertEquals(StreakOutcome.BROKEN, second.outcome)
        assertEquals(StreakState(current = 0, best = 5, freezes = 0), second.after)
    }

    @Test
    fun las_constantes_y_las_claves_de_resultado_son_las_que_se_guardan() {
        assertEquals(1, StreakRules.INITIAL_FREEZES)
        assertEquals(2, StreakRules.MAX_FREEZES)
        assertEquals(4, StreakRules.WEEKS_PER_FREEZE)
        StreakOutcome.entries.forEach { assertEquals(it, StreakOutcome.fromKey(it.key)) }
        assertNull(StreakOutcome.fromKey("otra"))
    }
}
