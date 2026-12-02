package com.eldraft.data.remote

import com.eldraft.core.config.ApiConfig
import com.eldraft.core.network.AuthTokenProvider
import com.eldraft.core.network.BaseApi
import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.DevCycleReport
import com.eldraft.data.models.DevQuestsRequest
import com.eldraft.data.models.DevQuestsResult
import com.eldraft.data.models.DevScanRequest
import com.eldraft.data.models.DevWeekAdvanceRequest
import com.eldraft.data.models.DevWeekReport
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*

/**
 * Herramientas del perfil de pruebas (`/api/v1/dev/…`). Solo existen con el
 * backend local en perfil de pruebas; sin él responden 404 sin cuerpo.
 */
class DevToolsApi(
    client: HttpClient,
    config: ApiConfig,
    tokenProvider: AuthTokenProvider,
) : BaseApi(client, config, tokenProvider) {

    /** Una vuelta completa del ciclo de gamificación, ya. */
    suspend fun runCycle(): DevCycleReport =
        client.post("$baseUrl/api/v1/dev/gamification/run") { auth() }.body()

    /** "Pasar N semanas": mueve los datos al pasado y corre el ciclo. */
    suspend fun advanceWeeks(weeks: Int): DevWeekReport =
        client.post("$baseUrl/api/v1/dev/week/advance") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(DevWeekAdvanceRequest(weeks))
        }.body()

    /** Reemplaza (o sortea, sin `keys`) los 3 retos de la semana. */
    suspend fun replaceQuests(request: DevQuestsRequest): DevQuestsResult =
        client.post("$baseUrl/api/v1/dev/quests") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body()

    /** Llegada sin QR, con las mismas reglas que el escaneo. */
    suspend fun registerArrival(request: DevScanRequest): AttendanceScanResult =
        client.post("$baseUrl/api/v1/dev/attendance/scan") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body()
}
