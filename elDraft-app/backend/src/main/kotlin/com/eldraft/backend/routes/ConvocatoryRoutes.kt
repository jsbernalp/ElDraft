package com.eldraft.backend.routes

import com.eldraft.backend.plugins.currentUserId
import com.eldraft.backend.plugins.optionalUserId
import com.eldraft.backend.repository.ConvocatoryCreate
import com.eldraft.backend.repository.ConvocatoryRecord
import com.eldraft.backend.repository.PositionSlot
import com.eldraft.backend.service.ConvocatoryCancelForbidden
import com.eldraft.backend.service.ConvocatoryService
import com.eldraft.backend.service.TeamPriorityInviteView
import com.eldraft.backend.service.TeamPriorityService
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.koin.ktor.ext.get
import java.util.UUID

@Serializable
data class PositionSlotDto(
    val position: String,
    val slots: Int,
)

@Serializable
data class CreateConvocatoryRequest(
    val lat: Double,
    val lng: Double,
    val addressText: String? = null,
    val positionSlots: List<PositionSlotDto>,
    val fee: Double = 0.0,
    val format: String,
    val ambiente: String,
    val scheduledAt: String,
    /** Confirma cancelar las postulaciones del organizador que choquen de horario. */
    val cancelConflicts: Boolean = false,
    /** Equipo al que se avisa primero (la convocatoria nace `team_only`). */
    val teamId: String? = null,
    /** Ventana exclusiva: 30, 60, 120 o 360 minutos. */
    val teamWindowMinutes: Int? = null,
)

/** "Voy" (con posición) o "No puedo" de un miembro del equipo. */
@Serializable
data class TeamResponseRequest(val accept: Boolean, val position: String? = null)

/** Una convocatoria de mis equipos esperando mi respuesta. */
@Serializable
data class TeamPriorityInviteDto(
    val convocatory: ConvocatoryDto,
    val teamName: String,
    val windowEndsAt: String,
    /** Posiciones con cupo libre (`slots` = cupos libres de esa posición). */
    val freePositions: List<PositionSlotDto>,
)

@Serializable
data class CancelConvocatoryRequest(val reason: String)

@Serializable
data class ConvocatoryDto(
    val id: String,
    val organizerId: String,
    val lat: Double,
    val lng: Double,
    val addressText: String? = null,
    val slotsNeeded: Int,
    val positionRequired: String,
    val positionSlots: List<PositionSlotDto> = emptyList(),
    val fee: Double = 0.0,
    val format: String,
    val ambiente: String,
    val status: String = "active",
    val scheduledAt: String,
    val organizerNoShow: Boolean = false,
    val pendingCount: Int = 0,
    /** Solo lo llena `/convocatories/mine`: en el resto de endpoints va en false. */
    val attended: Boolean = false,
    val cancellationReason: String? = null,
    val cancelledAt: String? = null,
    val teamId: String? = null,
    val teamName: String? = null,
    val teamWindowEndsAt: String? = null,
    /** Cupos libres; solo en convocatorias con equipo. El pin debe usarlo si viene. */
    val freeSlots: Int? = null,
    /** Solo para el organizador. */
    val teamResponded: Int? = null,
    val teamInvited: Int? = null,
    /** Solo en `/convocatories/mine`: "pending" | "recorded" | "unrecorded". Null en el resto. */
    val attendanceRecord: String? = null,
    /** Solo en `/convocatories/mine`: true si quien consulta puede calificar. */
    val canRate: Boolean = false,
)

fun Route.convocatoryRoutes() {
    val service = application.get<ConvocatoryService>()
    val teamPriority = application.get<TeamPriorityService>()

    route("/convocatories") {

        // Pines en un radio (PostGIS ST_DWithin). Público; si viene un token
        // válido, se ocultan las convocatorias del propio organizador.
        get("/nearby") {
            val lat = call.request.queryParameters["lat"]?.toDoubleOrNull()
                ?: throw IllegalArgumentException("lat es obligatorio")
            val lng = call.request.queryParameters["lng"]?.toDoubleOrNull()
                ?: throw IllegalArgumentException("lng es obligatorio")
            val radius = call.request.queryParameters["radius"]?.toDoubleOrNull() ?: 5000.0
            val viewer = call.optionalUserId()
            val results = service.getNearby(lat, lng, radius, excludeOrganizerId = viewer).map { it.toDto() }
            call.respond(HttpStatusCode.OK, results)
        }

        authenticate("firebase-auth") {
            // Crear convocatoria (El Draft).
            post {
                val organizerId = call.currentUserId()
                val body = call.receive<CreateConvocatoryRequest>()

                val created = service.create(
                    ConvocatoryCreate(
                        organizerId = organizerId,
                        lat = body.lat,
                        lng = body.lng,
                        addressText = body.addressText,
                        positionSlots = body.positionSlots.map { PositionSlot(it.position, it.slots) },
                        fee = body.fee,
                        format = body.format,
                        ambiente = body.ambiente,
                        scheduledAt = body.scheduledAt,
                        cancelConflicts = body.cancelConflicts,
                        teamId = body.teamId?.let { parseConvocatoryId(it) },
                        teamWindowMinutes = body.teamWindowMinutes,
                    )
                )

                // El pin (new_pin) lo emite el service solo cuando la convocatoria
                // se publica: con equipo sale al abrirse, no aquí.
                call.respond(HttpStatusCode.Created, created.toDto())
            }

            // Mis convocatorias (organizador autenticado).
            get("/mine") {
                val organizerId = call.currentUserId()
                call.respond(HttpStatusCode.OK, service.getMine(organizerId).map { it.toDto() })
            }
        }

        authenticate("firebase-auth") {
            // "Voy" / "No puedo" de un miembro del equipo durante la prioridad.
            // El "Voy" entra aprobado directamente (sin revisión del organizador).
            post("/{id}/team-response") {
                val playerId = call.currentUserId()
                val id = parseConvocatoryId(call.parameters["id"])
                val body = call.receive<TeamResponseRequest>()
                teamPriority.respond(id, playerId, body.accept, body.position)
                call.respond(HttpStatusCode.NoContent)
            }

            // "Abrir ya al público" (organizador, solo en team_only).
            post("/{id}/open") {
                val organizerId = call.currentUserId()
                val id = parseConvocatoryId(call.parameters["id"])
                call.respond(HttpStatusCode.OK, teamPriority.openNow(id, organizerId).toDto())
            }

            // Cancelar convocatoria (solo el organizador, antes de que empiece).
            delete("/{id}") {
                val callerId = call.currentUserId()
                val id = parseConvocatoryId(call.parameters["id"])
                val body = call.receive<CancelConvocatoryRequest>()
                // pin_closed lo emite el service, y solo si hubo pin.
                service.cancel(id, callerId, body.reason)

                call.respond(HttpStatusCode.NoContent)
            }
        }

        // Detalle de una convocatoria. Público.
        get("/{id}") {
            val id = parseConvocatoryId(call.parameters["id"])
            val convocatory = service.getById(id, viewerId = call.optionalUserId())
                ?: throw NoSuchElementException("Convocatoria no encontrada")
            call.respond(HttpStatusCode.OK, convocatory.toDto())
        }
    }
}

internal fun TeamPriorityInviteView.toDto() = TeamPriorityInviteDto(
    convocatory = convocatory.toDto(),
    teamName = teamName,
    windowEndsAt = windowEndsAt,
    freePositions = freePositions.map { PositionSlotDto(it.position, it.slots) },
)

private fun parseConvocatoryId(raw: String?): UUID {
    if (raw.isNullOrBlank()) throw IllegalArgumentException("Falta el id de la convocatoria")
    return try {
        UUID.fromString(raw)
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException("El id de la convocatoria no es un UUID válido")
    }
}

private fun ConvocatoryRecord.toDto() = ConvocatoryDto(
    id = id.toString(),
    organizerId = organizerId.toString(),
    lat = lat,
    lng = lng,
    addressText = addressText,
    slotsNeeded = slotsNeeded,
    positionRequired = positionRequired,
    positionSlots = positionSlots.map { PositionSlotDto(it.position, it.slots) },
    fee = fee,
    format = format,
    ambiente = ambiente,
    status = status,
    scheduledAt = scheduledAt,
    organizerNoShow = organizerNoShow,
    pendingCount = pendingCount,
    attended = attended,
    cancellationReason = cancellationReason,
    cancelledAt = cancelledAt,
    teamId = teamId?.toString(),
    teamName = teamName,
    teamWindowEndsAt = teamWindowEndsAt,
    freeSlots = freeSlots,
    teamResponded = teamResponded,
    teamInvited = teamInvited,
    attendanceRecord = attendanceRecord,
    canRate = canRate,
)
