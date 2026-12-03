package com.eldraft.data.remote

import com.eldraft.core.config.ApiConfig
import com.eldraft.core.network.AuthTokenProvider
import com.eldraft.core.network.BaseApi
import com.eldraft.data.models.ApprovalResponse
import com.eldraft.data.models.MyPostulation
import com.eldraft.data.models.Postulation
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.serialization.Serializable

/** Cuerpo de la postulación: la posición a la que aspira el jugador. */
@Serializable
private data class ApplyRequestBody(val position: String)

class PostulationApi(
    client: HttpClient,
    config: ApiConfig,
    tokenProvider: AuthTokenProvider,
) : BaseApi(client, config, tokenProvider) {

    suspend fun apply(convocatoryId: String, position: String): Postulation =
        client.post("$baseUrl/api/v1/convocatories/$convocatoryId/apply") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(ApplyRequestBody(position))
        }.body()

    suspend fun getApplicants(convocatoryId: String): List<Postulation> =
        client.get("$baseUrl/api/v1/convocatories/$convocatoryId/applicants") { auth() }.body()

    suspend fun getMine(): List<MyPostulation> =
        client.get("$baseUrl/api/v1/postulations/mine") { auth() }.body()

    /** Aprueba y devuelve la postulación en plano más `slotsLeft` / `filledMatch`. */
    suspend fun approve(postulationId: String): ApprovalResponse =
        client.put("$baseUrl/api/v1/postulations/$postulationId/approve") { auth() }.body()

    suspend fun reject(postulationId: String): Postulation =
        client.put("$baseUrl/api/v1/postulations/$postulationId/reject") { auth() }.body()

    suspend fun withdraw(postulationId: String) {
        client.delete("$baseUrl/api/v1/postulations/$postulationId") { auth() }
    }
}
