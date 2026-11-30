package com.eldraft.backend.service

import com.eldraft.backend.repository.PositionSlot
import com.eldraft.backend.repository.PostulationRecord
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class SlotMathTest {

    private val slots = listOf(PositionSlot("Delantero", 2), PositionSlot("Arquero", 1))

    private fun post(status: String, position: String = "Delantero", player: UUID = UUID.randomUUID()) =
        PostulationRecord(
            id = UUID.randomUUID(), convocatoryId = UUID.randomUUID(), playerId = player,
            position = position, status = status, createdAt = "2026-06-07T10:00:00", player = null,
        )

    @Test
    fun los_aprobados_restan_cupo() {
        val free = SlotMath.freeByPosition(slots, listOf(post("approved")))
        assertEquals(mapOf("Delantero" to 1, "Arquero" to 1), free)
    }

    @Test
    fun un_pendiente_del_equipo_resta_cupo() {
        val mate = UUID.randomUUID()
        val free = SlotMath.freeByPosition(slots, listOf(post("pending", player = mate)), teamPlayers = setOf(mate))
        assertEquals(1, free["Delantero"])
    }

    @Test
    fun un_pendiente_del_publico_no_resta_cupo() {
        val free = SlotMath.freeByPosition(slots, listOf(post("pending")), teamPlayers = setOf(UUID.randomUUID()))
        assertEquals(2, free["Delantero"])
    }

    @Test
    fun rechazados_y_cancelados_no_restan() {
        val free = SlotMath.freeSlots(slots, listOf(post("rejected"), post("cancelled")))
        assertEquals(3, free)
    }

    @Test
    fun aprobar_de_mas_en_una_posicion_no_llena_otra() {
        val over = List(4) { post("approved", position = "Delantero") }
        val free = SlotMath.freeByPosition(slots, over)
        assertEquals(0, free["Delantero"], "El sobrecupo no baja de 0")
        assertEquals(1, free["Arquero"], "El sobrecupo de delanteros no descuenta el arquero")
        assertEquals(1, SlotMath.freeSlots(slots, over))
    }

    @Test
    fun solo_aprobados_ignora_pendientes_del_equipo() {
        val mate = UUID.randomUUID()
        val posts = listOf(post("approved"), post("pending", player = mate))
        assertEquals(1, SlotMath.freeSlots(slots, posts, teamPlayers = setOf(mate)))
        assertEquals(2, SlotMath.freeApprovedOnly(slots, posts))
    }
}
