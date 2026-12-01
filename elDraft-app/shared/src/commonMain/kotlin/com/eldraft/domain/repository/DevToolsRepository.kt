package com.eldraft.domain.repository

import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.DevCycleReport
import com.eldraft.data.models.DevQuestsResult
import com.eldraft.data.models.DevWeekReport

/** Herramientas del perfil de pruebas del backend (`/api/v1/dev/…`). */
interface DevToolsRepository {

    @Throws(Exception::class)
    suspend fun runCycle(): DevCycleReport

    @Throws(Exception::class)
    suspend fun advanceWeeks(weeks: Int): DevWeekReport

    /** [playerId] null = quien llama; [keys] null = sortear. */
    @Throws(Exception::class)
    suspend fun replaceQuests(playerId: String?, keys: List<String>?): DevQuestsResult

    /** [playerId] null = quien llama. */
    @Throws(Exception::class)
    suspend fun registerArrival(convocatoryId: String, playerId: String?): AttendanceScanResult
}
