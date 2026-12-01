package com.eldraft.data.repository

import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.DevCycleReport
import com.eldraft.data.models.DevQuestsRequest
import com.eldraft.data.models.DevQuestsResult
import com.eldraft.data.models.DevScanRequest
import com.eldraft.data.models.DevWeekReport
import com.eldraft.data.remote.DevToolsApi
import com.eldraft.domain.repository.DevToolsRepository

class DevToolsRepositoryImpl(
    private val devToolsApi: DevToolsApi,
) : DevToolsRepository {

    override suspend fun runCycle(): DevCycleReport = devToolsApi.runCycle()

    override suspend fun advanceWeeks(weeks: Int): DevWeekReport = devToolsApi.advanceWeeks(weeks)

    override suspend fun replaceQuests(playerId: String?, keys: List<String>?): DevQuestsResult =
        devToolsApi.replaceQuests(DevQuestsRequest(playerId = playerId, keys = keys))

    override suspend fun registerArrival(convocatoryId: String, playerId: String?): AttendanceScanResult =
        devToolsApi.registerArrival(DevScanRequest(convocatoryId = convocatoryId, playerId = playerId))
}
