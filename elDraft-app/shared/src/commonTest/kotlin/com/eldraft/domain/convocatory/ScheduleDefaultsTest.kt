package com.eldraft.domain.convocatory

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Fecha del formulario de nueva convocatoria.
 *
 * El caso que importa es el nocturno: con la conversión anterior (zona local en
 * vez de UTC) un partido de las 7 p.m. en Colombia se iba al día siguiente en el
 * calendario, y al elegir un día se guardaba el anterior. La conversión pasa
 * siempre por UTC explícito, no por la zona del sistema, así que ya no depende de
 * ninguna zona global y el barrido de horas alcanza para cubrir el caso.
 */
class ScheduleDefaultsTest {
    private val now = LocalDateTime(2026, 5, 10, 18, 0)

    @Test
    fun el_calendario_marca_el_mismo_dia_a_cualquier_hora() {
        val date = LocalDate(2026, 8, 19)
        for (hour in 0..23) {
            val scheduledAt = LocalDateTime(date, LocalTime(hour, 30))
            val millis = scheduledAt.toPickerMillis()
            assertEquals(date, pickerMillisToLocalDate(millis), "El calendario corrió el día a las $hour:30")
        }
    }

    @Test
    fun elegir_un_dia_en_el_calendario_guarda_ese_dia() {
        // Ida y vuelta completa: el usuario abre el calendario con un partido a las
        // 11 p.m. y toca otro día. Antes esto devolvía el día anterior al tocado.
        val abierto = LocalDateTime(2026, 8, 19, 23, 0)
        val tocado = LocalDate(2026, 8, 25)

        // El diálogo abre marcando el día del partido...
        assertEquals(abierto.date, pickerMillisToLocalDate(abierto.toPickerMillis()))
        // ...y al aceptar otra celda se conserva la hora y se toma el día tocado.
        val guardado = LocalDateTime(pickerMillisToLocalDate(tocado.toPickerMillis()), abierto.time)
        assertEquals(LocalDateTime(2026, 8, 25, 23, 0), guardado)
    }

    @Test
    fun de_dia_propone_hoy_a_las_siete() {
        // 8:17 a.m.: quedan más de las 24 h... y desde luego más de 1 hora.
        val now = LocalDateTime(2026, 8, 19, 8, 17)
        assertEquals(LocalDateTime(2026, 8, 19, 19, 0), defaultScheduledAt(now))
    }

    @Test
    fun ya_entrada_la_tarde_propone_esta_noche_mas_tarde() {
        // 6:30 p.m.: hoy a las 7 ya no cumple la anticipación, pero la noche sigue
        // sirviendo. Se propone la siguiente hora en punto que sí cabe.
        val now = LocalDateTime(2026, 8, 19, 18, 30)
        assertEquals(LocalDateTime(2026, 8, 19, 20, 0), defaultScheduledAt(now))
    }

    @Test
    fun en_el_limite_exacto_no_propone_la_hora_del_borde() {
        // 6:00 p.m. en punto: hoy a las 7 empata con el mínimo, y el formulario
        // exige estrictamente más. Proponerlo dejaría la sección inválida al abrir.
        val now = LocalDateTime(2026, 8, 19, 18, 0)
        assertEquals(LocalDateTime(2026, 8, 19, 20, 0), defaultScheduledAt(now))
    }

    @Test
    fun pasadas_las_siete_propone_esta_misma_noche() {
        // 8:34 p.m. (el caso reportado): antes saltaba a mañana; ahora propone las
        // 10 de esta noche, que es lo que todavía se puede armar.
        val now = LocalDateTime(2026, 8, 19, 20, 34)
        assertEquals(LocalDateTime(2026, 8, 19, 22, 0), defaultScheduledAt(now))
    }

    @Test
    fun muy_de_noche_ya_propone_manana() {
        // 11:10 p.m.: la siguiente hora que cumpliría el mínimo cae de madrugada,
        // fuera de este día. Ahí sí toca mañana.
        val now = LocalDateTime(2026, 8, 19, 23, 10)
        assertEquals(LocalDateTime(2026, 8, 20, 19, 0), defaultScheduledAt(now))
    }

    @Test
    fun en_el_borde_de_medianoche_propone_manana() {
        // 10:34 p.m.: el mínimo cae a las 11:34 y la siguiente hora en punto es la
        // medianoche, que ya es otro día.
        val now = LocalDateTime(2026, 8, 19, 22, 34)
        assertEquals(LocalDateTime(2026, 8, 20, 19, 0), defaultScheduledAt(now))
    }

    @Test
    fun la_ultima_hora_que_todavia_cabe_hoy() {
        // 9:59 p.m.: alcanza para las 11 de esta noche, el último horario del día.
        val now = LocalDateTime(2026, 8, 19, 21, 59)
        assertEquals(LocalDateTime(2026, 8, 19, 23, 0), defaultScheduledAt(now))
    }

    @Test
    fun de_madrugada_propone_hoy() {
        // 1:00 a.m. del 19: el partido de esta noche sigue siendo hoy, no mañana.
        val now = LocalDateTime(2026, 8, 19, 1, 0)
        assertEquals(LocalDateTime(2026, 8, 19, 19, 0), defaultScheduledAt(now))
    }

    @Test
    fun earliest_con_segundos_redondea_al_minuto_siguiente_y_es_valido() {
        val n = LocalDateTime(2026, 5, 10, 18, 0, 30)
        val e = earliestSchedulable(n)
        assertEquals(LocalDateTime(2026, 5, 10, 19, 1), e)
        assertTrue(isSchedulable(e, n))
    }

    @Test
    fun earliest_con_now_exacto_es_un_minuto_despues_del_limite() {
        val n = LocalDateTime(2026, 5, 10, 18, 0)
        assertFalse(isSchedulable(LocalDateTime(2026, 5, 10, 19, 0), n))
        assertEquals(LocalDateTime(2026, 5, 10, 19, 1), earliestSchedulable(n))
    }

    @Test
    fun earliest_siempre_es_schedulable_y_cruza_medianoche() {
        for (n in listOf(
            LocalDateTime(2026, 5, 10, 18, 30, 20),
            LocalDateTime(2026, 5, 10, 18, 59, 59, 999_000_000),
            LocalDateTime(2026, 5, 10, 23, 30, 0),
        )) {
            val e = earliestSchedulable(n)
            assertTrue(isSchedulable(e, n), n.toString())
            assertEquals(0, e.second)
            assertEquals(0, e.nanosecond)
        }
        assertEquals(LocalDateTime(2026, 5, 11, 0, 31), earliestSchedulable(LocalDateTime(2026, 5, 10, 23, 30)))
    }

    @Test
    fun upcoming_days_incluye_hoy_temprano_y_son_14() {
        val d = upcomingDays(now)
        assertEquals(14, d.size)
        assertEquals(LocalDate(2026, 5, 10), d.first())
    }

    @Test
    fun upcoming_days_arranca_manana_si_hoy_no_admite_horas() {
        val d = upcomingDays(LocalDateTime(2026, 5, 10, 23, 30))
        assertEquals(LocalDate(2026, 5, 11), d.first())
        assertEquals(14, d.size)
    }

    @Test
    fun upcoming_days_cruza_mes_y_ano() {
        val d = upcomingDays(LocalDateTime(2026, 12, 25, 10, 0))
        assertEquals(LocalDate(2027, 1, 7), d.last())
        assertEquals(LocalDate(2026, 12, 31), d[6])
        assertEquals(LocalDate(2027, 1, 1), d[7])
    }

    @Test
    fun available_hours_a_las_1830_las_7pm_no_valen_y_las_8pm_si() {
        val h = availableHours(LocalDate(2026, 5, 10), LocalDateTime(2026, 5, 10, 18, 30))
        assertFalse(LocalTime(19, 0) in h)
        assertTrue(LocalTime(20, 0) in h)
        assertEquals(LocalTime(20, 0), h.first())
    }

    @Test
    fun with_date_conserva_la_hora_si_sigue_valiendo() {
        val cur = LocalDateTime(2026, 5, 10, 21, 0)
        assertEquals(LocalDateTime(2026, 5, 12, 21, 0), withDate(cur, LocalDate(2026, 5, 12), now))
    }

    @Test
    fun with_date_ajusta_al_primer_preset_valido() {
        val n = LocalDateTime(2026, 5, 10, 18, 30)
        val cur = LocalDateTime(2026, 5, 11, 19, 0)
        assertEquals(LocalDateTime(2026, 5, 10, 20, 0), withDate(cur, LocalDate(2026, 5, 10), n))
    }

    @Test
    fun with_date_sin_presets_validos_usa_earliest_incluso_cruzando_medianoche() {
        val n = LocalDateTime(2026, 5, 10, 22, 30)
        val r = withDate(LocalDateTime(2026, 5, 11, 19, 0), LocalDate(2026, 5, 10), n)
        assertEquals(LocalDateTime(2026, 5, 10, 23, 31), r)
        val n2 = LocalDateTime(2026, 5, 10, 23, 30)
        assertEquals(LocalDateTime(2026, 5, 11, 0, 31), withDate(LocalDateTime(2026, 5, 11, 19, 0), LocalDate(2026, 5, 10), n2))
    }

    @Test
    fun upcoming_days_en_el_borde_de_las_2259() {
        // hoy admite hora mientras 23:59 > now + 1h: 22:58:59 sí, 22:59:00 no (estricto).
        assertEquals(LocalDate(2026, 5, 10), upcomingDays(LocalDateTime(2026, 5, 10, 22, 58, 59)).first())
        assertEquals(LocalDate(2026, 5, 11), upcomingDays(LocalDateTime(2026, 5, 10, 22, 59, 0)).first())
    }

    @Test
    fun available_hours_en_un_dia_futuro_devuelve_los_5_presets() {
        val h = availableHours(LocalDate(2026, 5, 12), LocalDateTime(2026, 5, 10, 18, 30))
        assertEquals(HOUR_PRESETS, h)
        assertEquals(5, h.size)
    }
}
