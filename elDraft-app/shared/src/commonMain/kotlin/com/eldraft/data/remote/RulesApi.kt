package com.eldraft.data.remote

import com.eldraft.core.config.ApiConfig
import com.eldraft.core.network.AuthTokenProvider
import com.eldraft.core.network.BaseApi
import com.eldraft.data.models.GameRulesDto
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*

/** Reglas de tiempo que publica el backend (perfil de producción o de pruebas). */
class RulesApi(
    client: HttpClient,
    config: ApiConfig,
    tokenProvider: AuthTokenProvider,
) : BaseApi(client, config, tokenProvider) {

    /** GET /api/v1/rules. Pública a propósito (sin `auth()`): se pide antes del login. */
    suspend fun rules(): GameRulesDto =
        client.get("$baseUrl/api/v1/rules").body()
}
