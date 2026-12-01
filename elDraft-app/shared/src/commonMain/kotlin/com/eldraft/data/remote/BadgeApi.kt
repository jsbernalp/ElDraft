package com.eldraft.data.remote

import com.eldraft.core.config.ApiConfig
import com.eldraft.core.network.AuthTokenProvider
import com.eldraft.core.network.BaseApi
import com.eldraft.data.models.BadgeList
import com.eldraft.data.models.MarkBadgesSeenRequest
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*

/** Insignias (capa 3b): catálogo con avance y marca de "ya celebrada". */
class BadgeApi(
    client: HttpClient,
    config: ApiConfig,
    tokenProvider: AuthTokenProvider,
) : BaseApi(client, config, tokenProvider) {

    /** Las 9 insignias de quien llama, en el orden del catálogo. */
    suspend fun myBadges(): BadgeList =
        client.get("$baseUrl/api/v1/me/badges") { auth() }.body()

    /** La app ya celebró estas insignias (204 sin cuerpo). */
    suspend fun markSeen(keys: List<String>) {
        client.post("$baseUrl/api/v1/me/badges/seen") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(MarkBadgesSeenRequest(keys))
        }
    }
}
