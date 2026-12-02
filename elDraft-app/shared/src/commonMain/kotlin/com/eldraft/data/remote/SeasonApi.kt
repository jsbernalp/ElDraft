package com.eldraft.data.remote

import com.eldraft.core.config.ApiConfig
import com.eldraft.core.network.AuthTokenProvider
import com.eldraft.core.network.BaseApi
import com.eldraft.data.models.MarkCardsSeenRequest
import com.eldraft.data.models.Season
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*

/** "Tu temporada" (capa 3a): puntos de confianza y racha semanal. */
class SeasonApi(
    client: HttpClient,
    config: ApiConfig,
    tokenProvider: AuthTokenProvider,
) : BaseApi(client, config, tokenProvider) {

    /** Temporada de quien llama: puntos, racha, franja de 8 semanas y últimas líneas. */
    suspend fun mySeason(): Season =
        client.get("$baseUrl/api/v1/me/season") { auth() }.body()

    /** La app ya mostró estas tarjetas (204 sin cuerpo). */
    suspend fun markCardsSeen(ids: List<String>) {
        client.post("$baseUrl/api/v1/me/cards/seen") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(MarkCardsSeenRequest(ids))
        }
    }
}
