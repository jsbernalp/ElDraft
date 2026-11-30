package com.eldraft.domain.profile

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CromoTierTest {

    @Test
    fun umbrales_de_partidos_con_asistencia_perfecta() {
        assertEquals(CromoTier.NOVATO, CromoTier.of(0, 100.0))
        assertEquals(CromoTier.NOVATO, CromoTier.of(19, 100.0))
        assertEquals(CromoTier.TITULAR, CromoTier.of(20, 100.0))
        assertEquals(CromoTier.TITULAR, CromoTier.of(39, 100.0))
        assertEquals(CromoTier.CRACK, CromoTier.of(40, 100.0))
        assertEquals(CromoTier.CRACK, CromoTier.of(74, 100.0))
        assertEquals(CromoTier.IDOLO, CromoTier.of(75, 100.0))
    }

    @Test
    fun idolo_exige_95_por_ciento_de_asistencia() {
        assertEquals(CromoTier.CRACK, CromoTier.of(75, 94.9))
        assertEquals(CromoTier.IDOLO, CromoTier.of(75, 95.0))
        assertEquals(CromoTier.CRACK, CromoTier.of(200, 50.0))
    }

    @Test
    fun la_asistencia_baja_no_afecta_los_niveles_por_debajo_de_idolo() {
        assertEquals(CromoTier.TITULAR, CromoTier.of(20, 10.0))
        assertEquals(CromoTier.CRACK, CromoTier.of(40, 10.0))
    }

    @Test
    fun progreso_cuenta_los_partidos_que_faltan_para_el_siguiente_nivel() {
        val novato = CromoTier.progress(5, 100.0)
        assertEquals(CromoTier.NOVATO, novato.current)
        assertEquals(CromoTier.TITULAR, novato.next)
        assertEquals(15, novato.matchesLeft)
        assertFalse(novato.needsAttendance)

        val titular = CromoTier.progress(39, 80.0)
        assertEquals(CromoTier.CRACK, titular.next)
        assertEquals(1, titular.matchesLeft)
        assertFalse(titular.needsAttendance)
    }

    @Test
    fun progreso_en_crack_con_75_o_mas_solo_pide_asistencia() {
        val p = CromoTier.progress(80, 90.0)
        assertEquals(CromoTier.CRACK, p.current)
        assertEquals(CromoTier.IDOLO, p.next)
        assertEquals(0, p.matchesLeft)
        assertTrue(p.needsAttendance)
    }

    @Test
    fun progreso_en_crack_con_menos_de_75_pide_partidos_y_asistencia_si_falta() {
        val conAsistencia = CromoTier.progress(50, 97.0)
        assertEquals(25, conAsistencia.matchesLeft)
        assertFalse(conAsistencia.needsAttendance)

        val sinAsistencia = CromoTier.progress(50, 90.0)
        assertEquals(25, sinAsistencia.matchesLeft)
        assertTrue(sinAsistencia.needsAttendance)
    }

    @Test
    fun progreso_en_idolo_no_tiene_siguiente_nivel() {
        val p = CromoTier.progress(100, 99.0)
        assertEquals(CromoTier.IDOLO, p.current)
        assertNull(p.next)
        assertEquals(0, p.matchesLeft)
        assertFalse(p.needsAttendance)
    }

    @Test
    fun subir_de_nivel_se_celebra_y_bajar_o_la_primera_vez_no() {
        assertTrue(CromoTier.didLevelUp(CromoTier.NOVATO, CromoTier.TITULAR))
        assertTrue(CromoTier.didLevelUp(CromoTier.TITULAR, CromoTier.IDOLO))
        assertFalse(CromoTier.didLevelUp(null, CromoTier.CRACK))
        assertFalse(CromoTier.didLevelUp(CromoTier.CRACK, CromoTier.CRACK))
        assertFalse(CromoTier.didLevelUp(CromoTier.IDOLO, CromoTier.CRACK))
    }
}
