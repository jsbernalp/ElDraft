package com.eldraft.backend.routes

import com.eldraft.backend.plugins.currentUserId
import com.eldraft.backend.repository.MyPostulationRecord
import com.eldraft.backend.repository.PostulationRecord
import com.eldraft.backend.service.ApprovalResult
import com.eldraft.backend.service.CardService
import com.eldraft.backend.service.PostulationService
import com.eldraft.backend.service.PostulationWithdrawForbidden
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.koin.ktor.ext.get
import org.slf4j.LoggerFactory
import java.util.UUID

/** Cuerpo de la postulación: posición a la que aspira el jugador. */
@Serializable
data class ApplyRequest(val position: String)

/**
 * `cards` (capa 3c): colores (yellow | red) de las tarjetas activas del
 * postulante, la más antigua primero; vacía si no tiene o si falló la consulta.
 */
@Serializable
data class PostulantSummaryDto(
    val userId: String,
    val name: String,
    val avatarUrl: String? = null,
    val positionPrimary: String? = null,
    val dominantFoot: String? = null,
    val skillScore: Double? = null,
    val sportsmanshipScore: Double? = null,
    val responsibilityScore: Double? = null,
    val attendancePct: Double? = null,
    val totalMatches: Int? = null,
    val cards: List<String> = emptyList(),
)

@Serializable
data class PostulationDto(
    val id: String,
    val convocatoryId: String,
    val playerId: String,
    val position: String? = null,
    val status: String,
    val createdAt: String,
    val player: PostulantSummaryDto? = null,
)

/**
 * Respuesta de aprobar: los mismos campos de [PostulationDto] (plano, para que un
 * cliente viejo que decodifica PostulationDto con ignoreUnknownKeys siga
 * funcionando) más los cupos que quedan y si esta aprobación llenó el partido.
 */
@Serializable
data class ApprovalDto(
    val id: String,
    val convocatoryId: String,
    val playerId: String,
    val position: String? = null,
    val status: String,
    val createdAt: String,
    val player: PostulantSummaryDto? = null,
    val slotsLeft: Int,
    val filledMatch: Boolean,
)

/** Mi postulación con la convocatoria embebida (vista "mis partidos" del jugador). */
@Serializable
data class MyPostulationDto(
    val id: String,
    val status: String,
    val convocatory: ConvocatoryDto,
    /** True si el jugador ya registró su asistencia (escaneó el QR). */
    val attended: Boolean = false,
    /** "pending" | "recorded" | "unrecorded" según el estado de asistencia del partido. */
    val attendanceRecord: String? = null,
    /** True si el jugador puede calificar en el partido. */
    val canRate: Boolean = false,
)

private val log = LoggerFactory.getLogger("PostulationRoutes")

fun Route.postulationRoutes() {
    val service = application.get<PostulationService>()
    val cardService = application.get<CardService>()

    // Las tarjetas son un añadido de la lista: una consulta para todos, y si falla, ninguna.
    fun cardsOf(playerIds: Collection<UUID>): Map<UUID, List<String>> = try {
        cardService.activeColors(playerIds).mapValues { (_, colors) -> colors.map { it.key } }
    } catch (e: Exception) {
        log.warn("Postulantes sin tarjetas: ${e.message}")
        emptyMap()
    }

    authenticate("firebase-auth") {

        route("/convocatories/{convocatoryId}") {

            // Un jugador se postula a la convocatoria (eligiendo posición).
            post("/apply") {
                val convocatoryId = parseUuid(call.parameters["convocatoryId"], "convocatoryId")
                val playerId = call.currentUserId()
                val body = call.receive<ApplyRequest>()
                val created = service.apply(convocatoryId, playerId, body.position)
                call.respond(HttpStatusCode.Created, created.toDto())
            }

            // El organizador lista los postulantes (con su ficha).
            get("/applicants") {
                val convocatoryId = parseUuid(call.parameters["convocatoryId"], "convocatoryId")
                val requesterId = call.currentUserId()
                val records = service.getApplicants(convocatoryId, requesterId)
                val cards = cardsOf(records.map { it.playerId })
                val applicants = records.map { it.toDto(cards[it.playerId].orEmpty()) }
                call.respond(HttpStatusCode.OK, applicants)
            }
        }

        // Mis postulaciones (jugador): partidos a los que me postulé.
        get("/postulations/mine") {
            val playerId = call.currentUserId()
            val list = service.getMyPostulations(playerId).map { it.toMyDto() }
            call.respond(HttpStatusCode.OK, list)
        }

        route("/postulations/{id}") {
            put("/approve") {
                val id = parseUuid(call.parameters["id"], "id")
                val requesterId = call.currentUserId()
                call.respond(HttpStatusCode.OK, service.approve(id, requesterId).toDto())
            }

            put("/reject") {
                val id = parseUuid(call.parameters["id"], "id")
                val requesterId = call.currentUserId()
                call.respond(HttpStatusCode.OK, service.reject(id, requesterId).toDto())
            }

            // El jugador retira su propia postulación.
            delete {
                val id = parseUuid(call.parameters["id"], "id")
                val callerId = call.currentUserId()
                service.withdraw(id, callerId)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

private fun parseUuid(raw: String?, field: String): UUID {
    if (raw.isNullOrBlank()) throw IllegalArgumentException("Falta $field")
    return try {
        UUID.fromString(raw)
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException("$field no es un UUID válido")
    }
}

private fun PostulationRecord.toDto(cards: List<String> = emptyList()) = PostulationDto(
    id = id.toString(),
    convocatoryId = convocatoryId.toString(),
    playerId = playerId.toString(),
    position = position,
    status = status,
    createdAt = createdAt,
    player = player?.let {
        PostulantSummaryDto(
            userId = it.userId.toString(),
            name = it.name,
            avatarUrl = it.avatarUrl,
            positionPrimary = it.positionPrimary,
            dominantFoot = it.dominantFoot,
            skillScore = it.skillScore,
            sportsmanshipScore = it.sportsmanshipScore,
            responsibilityScore = it.responsibilityScore,
            attendancePct = it.attendancePct,
            totalMatches = it.totalMatches,
            cards = cards,
        )
    },
)

private fun ApprovalResult.toDto(): ApprovalDto {
    val p = record.toDto()
    return ApprovalDto(
        id = p.id,
        convocatoryId = p.convocatoryId,
        playerId = p.playerId,
        position = p.position,
        status = p.status,
        createdAt = p.createdAt,
        player = p.player,
        slotsLeft = slotsLeft,
        filledMatch = filledMatch,
    )
}

private fun MyPostulationRecord.toMyDto() = MyPostulationDto(
    id = id.toString(),
    status = status,
    attended = attended,
    attendanceRecord = attendanceRecord,
    canRate = canRate,
    convocatory = ConvocatoryDto(
        id = convocatory.id.toString(),
        organizerId = convocatory.organizerId.toString(),
        lat = convocatory.lat,
        lng = convocatory.lng,
        addressText = convocatory.addressText,
        slotsNeeded = convocatory.slotsNeeded,
        positionRequired = convocatory.positionRequired,
        fee = convocatory.fee,
        format = convocatory.format,
        ambiente = convocatory.ambiente,
        status = convocatory.status,
        scheduledAt = convocatory.scheduledAt,
    ),
)
