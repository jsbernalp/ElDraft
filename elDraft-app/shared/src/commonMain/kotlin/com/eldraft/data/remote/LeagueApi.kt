package com.eldraft.data.remote

import com.eldraft.core.config.ApiConfig
import com.eldraft.core.network.AuthTokenProvider
import com.eldraft.core.network.BaseApi
import com.eldraft.data.models.LeagueCurrent
import com.eldraft.data.models.MarkLeagueResultSeenRequest
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*

/** Ligas (capa 3d): clasificación de la semana en curso y resultado visto. */
class LeagueApi(
    client: HttpClient,
    config: ApiConfig,
    tokenProvider: AuthTokenProvider,
) : BaseApi(client, config, tokenProvider) {

    /** Liga de quien llama: estado, clasificación y último resultado. */
    suspend fun current(): LeagueCurrent =
        client.get("$baseUrl/api/v1/leagues/current") { auth() }.body()

    /** La app ya mostró el resultado de esa semana (204 sin cuerpo). */
    suspend fun markResultSeen(weekStart: String) {
        client.post("$baseUrl/api/v1/leagues/result/seen") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(MarkLeagueResultSeenRequest(weekStart))
        }
    }
}
