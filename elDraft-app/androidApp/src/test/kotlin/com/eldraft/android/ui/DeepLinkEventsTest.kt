package com.eldraft.android.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DeepLinkEventsTest {

    @Test
    fun sin_emitir_no_hay_evento_pendiente() {
        assertNull(DeepLinkEvents<String>().pending.value)
    }

    @Test
    fun emitir_publica_el_enlace_como_evento_pendiente() {
        val events = DeepLinkEvents<String>()
        events.emit("eldraft://league")
        assertEquals("eldraft://league", events.pending.value?.payload)
    }

    @Test
    fun el_mismo_enlace_dos_veces_emite_dos_eventos_distintos() {
        val events = DeepLinkEvents<String>()
        events.emit("eldraft://league")
        val primero = events.pending.value
        events.consume(primero!!)
        events.emit("eldraft://league")
        val segundo = events.pending.value

        assertNotNull(segundo)
        assertEquals(primero.payload, segundo.payload)
        assertNotEquals(primero, segundo)
    }

    @Test
    fun el_mismo_enlace_sin_consumir_el_primero_tambien_cambia_de_evento() {
        val events = DeepLinkEvents<String>()
        events.emit("eldraft://league")
        val primero = events.pending.value
        events.emit("eldraft://league")
        assertNotEquals(primero, events.pending.value)
    }

    @Test
    fun consumir_limpia_el_evento_y_no_lo_vuelve_a_emitir() {
        val events = DeepLinkEvents<String>()
        events.emit("eldraft://badges")
        events.consume(events.pending.value!!)
        assertNull(events.pending.value)
    }

    @Test
    fun consumir_un_evento_viejo_conserva_el_mas_reciente() {
        val events = DeepLinkEvents<String>()
        events.emit("eldraft://badges")
        val viejo = events.pending.value!!
        events.emit("eldraft://season")

        events.consume(viejo)

        assertEquals("eldraft://season", events.pending.value?.payload)
    }
}
