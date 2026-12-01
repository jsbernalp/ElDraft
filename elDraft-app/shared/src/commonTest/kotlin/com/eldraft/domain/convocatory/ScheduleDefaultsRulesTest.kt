package com.eldraft.domain.convocatory

import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.GameRules
import com.eldraft.domain.rules.TESTING_RULES
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Agenda del formulario con la anticipación del perfil de pruebas (> 2 min). */
class ScheduleDefaultsRulesTest {
    private val now = LocalDateTime(2026, 5, 10, 15, 0, 0)

    @AfterTest
    fun tearDown() = ActiveGameRules.reset()

    @Test
    fun agendable_a_dos_minutos_y_un_segundo_y_no_a_dos_exactos() {
        assertTrue(isSchedulable(LocalDateTime(2026, 5, 10, 15, 2, 1), now, TESTING_RULES))
        assertFalse(isSchedulable(LocalDateTime(2026, 5, 10, 15, 2, 0), now, TESTING_RULES))
    }

    @Test
    fun el_primer_minuto_agendable_es_a_tres_minutos() {
        assertEquals(LocalDateTime(2026, 5, 10, 15, 3), earliestSchedulable(now, TESTING_RULES))
        assertEquals(LocalDateTime(2026, 5, 10, 15, 3), earliestSchedulable(LocalDateTime(2026, 5, 10, 15, 0, 40), TESTING_RULES))
    }

    @Test
    fun la_sugerencia_del_formulario_es_en_unos_cinco_minutos() {
        val suggested = defaultScheduledAt(now, TESTING_RULES)
        assertEquals(LocalDateTime(2026, 5, 10, 15, 6), suggested)
        assertTrue(isSchedulable(suggested, now, TESTING_RULES))
        // Con segundos de por medio sigue en el rango de +5 / +6 min.
        assertEquals(LocalDateTime(2026, 5, 10, 15, 6), defaultScheduledAt(LocalDateTime(2026, 5, 10, 15, 0, 50), TESTING_RULES))
    }

    @Test
    fun la_sugerencia_de_pruebas_cruza_la_medianoche_sin_romperse() {
        val late = LocalDateTime(2026, 5, 10, 23, 58)
        assertEquals(LocalDateTime(2026, 5, 11, 0, 4), defaultScheduledAt(late, TESTING_RULES))
    }

    @Test
    fun hoy_sigue_disponible_hasta_tres_minutos_antes_de_medianoche() {
        assertEquals(LocalDate(2026, 5, 10), upcomingDays(LocalDateTime(2026, 5, 10, 23, 56), TESTING_RULES).first())
        assertEquals(LocalDate(2026, 5, 11), upcomingDays(LocalDateTime(2026, 5, 10, 23, 57), TESTING_RULES).first())
    }

    @Test
    fun las_horas_preset_y_el_cambio_de_dia_usan_la_anticipacion_de_pruebas() {
        // A las 17:59 la de las 6 p.m. ya cabe con 2 min, pero no con 1 h.
        val beforeSix = LocalDateTime(2026, 5, 10, 17, 57)
        assertEquals(LocalTime(18, 0), availableHours(beforeSix.date, beforeSix, TESTING_RULES).first())
        assertEquals(LocalTime(19, 0), availableHours(beforeSix.date, beforeSix, GameRules.PRODUCTION).first())
        val current = LocalDateTime(2026, 5, 9, 18, 0)
        assertEquals(LocalDateTime(2026, 5, 10, 18, 0), withDate(current, beforeSix.date, beforeSix, TESTING_RULES))
    }

    @Test
    fun produccion_explicita_da_lo_mismo_que_la_firma_vieja() {
        for (hour in 0..23) {
            val t = LocalDateTime(2026, 5, 10, hour, 30)
            assertEquals(defaultScheduledAt(t), defaultScheduledAt(t, GameRules.PRODUCTION), "a las $hour:30")
            assertEquals(earliestSchedulable(t), earliestSchedulable(t, GameRules.PRODUCTION))
            assertEquals(upcomingDays(t), upcomingDays(t, GameRules.PRODUCTION))
        }
    }

    @Test
    fun la_firma_vieja_sigue_las_reglas_vigentes_tras_la_sync() {
        val in5 = LocalDateTime(2026, 5, 10, 15, 5)
        assertFalse(isSchedulable(in5, now))
        ActiveGameRules.update(TESTING_RULES)
        assertTrue(isSchedulable(in5, now))
        assertEquals(LocalDateTime(2026, 5, 10, 15, 6), defaultScheduledAt(now))
    }

    @Test
    fun el_formulario_valida_con_las_reglas_que_recibe() {
        val input = DraftInput(scheduledAt = LocalDateTime(2026, 5, 10, 15, 5), now = now, rules = TESTING_RULES)
        assertTrue(input.scheduledAtValid)
        assertFalse(input.copy(rules = GameRules.PRODUCTION).scheduledAtValid)
    }
}
