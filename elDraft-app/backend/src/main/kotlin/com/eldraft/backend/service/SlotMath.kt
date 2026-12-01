package com.eldraft.backend.service

import com.eldraft.backend.repository.PositionSlot
import com.eldraft.backend.repository.PostulationRecord
import java.util.UUID

/**
 * Aritmética de cupos libres, sin base de datos. Es la única fórmula: la usan
 * la prioridad de equipo ([TeamPriorityService.freeByPosition]) y la respuesta
 * de aprobar ([PostulationService.approve]), para que el número que ve el
 * organizador sea el mismo en todas partes.
 */
object SlotMath {

    /**
     * libres(pos) = max(0, cupos − aprobados − pendientes de [teamPlayers]).
     *
     * Los pendientes del público no restan: el organizador aún no los aceptó. Los
     * del equipo sí; desde que el "Voy" entra aprobado, esa rama solo cubre filas
     * anteriores a ese cambio y a un miembro cuya invitación venció y se postuló
     * por la vía pública. El
     * `max(0)` es por posición, así que aprobar de más en una posición no
     * descuenta cupos de otra. Las postulaciones a posiciones que la convocatoria
     * no pide no cuentan para nada.
     */
    fun freeByPosition(
        slots: List<PositionSlot>,
        postulations: List<PostulationRecord>,
        teamPlayers: Set<UUID> = emptySet(),
    ): Map<String, Int> {
        val taken = postulations
            .filter { it.status == "approved" || (it.status == "pending" && it.playerId in teamPlayers) }
            .groupingBy { it.position }
            .eachCount()
        return slots.associate { it.position to maxOf(0, it.slots - (taken[it.position] ?: 0)) }
    }

    /** Suma de [freeByPosition]. */
    fun freeSlots(
        slots: List<PositionSlot>,
        postulations: List<PostulationRecord>,
        teamPlayers: Set<UUID> = emptySet(),
    ): Int = freeByPosition(slots, postulations, teamPlayers).values.sum()

    /** Cupos libres contando solo aprobados: lo que decide si el partido quedó completo. */
    fun freeApprovedOnly(slots: List<PositionSlot>, postulations: List<PostulationRecord>): Int =
        freeSlots(slots, postulations, teamPlayers = emptySet())
}
