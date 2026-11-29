package com.eldraft.domain.convocatory

import com.eldraft.data.models.DomainCatalogs
import com.eldraft.data.models.PositionSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LineupTest {
    private val totals = mapOf("Fútbol 5" to 5, "Fútbol 7" to 7, "Fútbol 8" to 8, "Fútbol 9" to 9, "Fútbol 11" to 11)

    private fun f(format: String, name: String) = Lineups.forFormat(format).first { it.name == name }

    @Test
    fun cada_formato_suma_sus_jugadores_y_arranca_con_arquero() {
        assertEquals(totals.keys, DomainCatalogs.FORMATS.toSet())
        for (format in DomainCatalogs.FORMATS) {
            val formations = Lineups.forFormat(format)
            assertTrue(formations.isNotEmpty(), format)
            for (fm in formations) {
                val spots = Lineups.spots(fm)
                assertEquals(totals.getValue(format), spots.size, "$format ${fm.name}")
                assertEquals("Arquero", spots[0].position)
            }
        }
    }

    @Test
    fun posiciones_validas_y_extremo_solo_en_formaciones_con_extremos() {
        for (format in DomainCatalogs.FORMATS) for (fm in Lineups.forFormat(format)) {
            val positions = Lineups.spots(fm).map { it.position }
            assertTrue(positions.all { it in DomainCatalogs.POSITIONS }, fm.name)
            assertEquals(fm.name in setOf("3-2-3", "4-3-3"), "Extremo" in positions, fm.name)
        }
    }

    @Test
    fun formato_desconocido_es_vacio() {
        assertEquals(emptyList(), Lineups.forFormat("Fútbol 3"))
    }

    @Test
    fun coordenadas_dentro_de_cero_y_uno() {
        for (format in DomainCatalogs.FORMATS) for (fm in Lineups.forFormat(format)) {
            Lineups.spots(fm).forEach {
                assertTrue(it.x in 0f..1f && it.y in 0f..1f, "${fm.name} $it")
            }
        }
    }

    @Test
    fun toPositionSlots_agrupa_y_ordena() {
        val spots = Lineups.spots(f("Fútbol 7", "2-3-1"))
        assertEquals(
            listOf(PositionSlot("Arquero", 1), PositionSlot("Defensa", 2)),
            Lineups.toPositionSlots(spots, setOf(2, 0, 1)),
        )
    }

    @Test
    fun toPositionSlots_vacio_e_indice_fuera_de_rango() {
        val spots = Lineups.spots(f("Fútbol 7", "2-3-1"))
        assertEquals(emptyList(), Lineups.toPositionSlots(spots, emptySet()))
        assertEquals(emptyList(), Lineups.toPositionSlots(spots, setOf(99, -1)))
    }

    @Test
    fun remap_conserva_defensas_al_cambiar_formacion() {
        val a = Lineups.spots(f("Fútbol 11", "4-4-2"))
        val b = Lineups.spots(f("Fútbol 11", "3-5-2"))
        val r = Lineups.remapMissing(a, b, setOf(1, 2))
        assertEquals(listOf(PositionSlot("Defensa", 2)), Lineups.toPositionSlots(b, r))
    }

    @Test
    fun remap_descarta_extremos_que_no_existen() {
        val a = Lineups.spots(f("Fútbol 11", "4-3-3"))
        val b = Lineups.spots(f("Fútbol 11", "4-4-2"))
        val extremos = a.indices.filter { a[it].position == "Extremo" }.toSet()
        assertEquals(emptySet(), Lineups.remapMissing(a, b, extremos))
    }

    @Test
    fun remap_recorta_lo_que_no_cabe() {
        val a = Lineups.spots(f("Fútbol 11", "3-5-2"))
        val b = Lineups.spots(f("Fútbol 11", "4-4-2"))
        val meds = a.indices.filter { a[it].position == "Mediocampista" }.toSet()
        assertEquals(5, meds.size)
        assertEquals(listOf(PositionSlot("Mediocampista", 4)), Lineups.toPositionSlots(b, Lineups.remapMissing(a, b, meds)))
    }
}
