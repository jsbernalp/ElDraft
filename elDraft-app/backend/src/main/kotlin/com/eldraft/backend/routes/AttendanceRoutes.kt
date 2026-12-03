package com.eldraft.backend.routes

import com.eldraft.backend.plugins.currentUserId
import com.eldraft.backend.service.AttendanceService
import com.eldraft.backend.service.MatchSummaryExtras
import com.eldraft.backend.service.SeasonService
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

@Serializable
data class GenerateQrRequest(val convocatoryId: String)

@Serializable
data class GenerateQrResponse(val qrCode: String, val expiresInSeconds: Long)

@Serializable
data class ScanQrRequest(val qrCode: String)

@Serializable
data class ScanQrResponse(val validated: Boolean, val convocatoryId: String, val playerId: String)

/**
 * Resumen del partido para quien escaneó. `minutesBeforeStart`: positivo = llegó
 * antes, 0 = a la hora, negativo = tarde. Fechas en hora local sin zona
 * (`2026-06-10T18:52:00`).
 *
 * `points` y `streak` (capa 3a) no llevan default: viajan siempre, como null
 * cuando no aplican (partido anterior al lanzamiento / sin ficha de jugador).
 * `badges` (capa 3b) igual: null si el partido es anterior al lanzamiento, está
 * cancelado o falló el bloque de insignias.
 */
@Serializable
data class MatchSummaryDto(
    val convocatoryId: String,
    val validated: Boolean,
    val scannedAt: String,
    val scheduledAt: String,
    val minutesBeforeStart: Int? = null,
    val format: String,
    val addressText: String? = null,
    val totalMatches: Int? = null,
    val attendancePct: Double? = null,
    val points: MatchPointsDto?,
    val streak: StreakDto?,
    val badges: MatchBadgesDto?,
)

private val log = LoggerFactory.getLogger("AttendanceRoutes")

fun Route.attendanceRoutes() {
    val service = application.get<AttendanceService>()
    val season = application.get<SeasonService>()

    authenticate("firebase-auth") {
        route("/attendance") {

            // El organizador genera el QR de su convocatoria (expira en 10 min).
            post("/generate-qr") {
                val requesterId = call.currentUserId()
                val body = call.receive<GenerateQrRequest>()
                val convocatoryId = parseUuid(body.convocatoryId, "convocatoryId")
                val qr = service.generateQr(convocatoryId, requesterId)
                call.respond(
                    HttpStatusCode.Created,
                    GenerateQrResponse(qrCode = qr.token, expiresInSeconds = qr.expiresInSeconds),
                )
            }

            // El jugador aprobado escanea el QR para registrar su asistencia.
            post("/scan") {
                val playerId = call.currentUserId()
                val body = call.receive<ScanQrRequest>()
                val result = service.scan(body.qrCode, playerId)
                call.respond(
                    HttpStatusCode.OK,
                    ScanQrResponse(
                        validated = result.validated,
                        convocatoryId = result.convocatoryId,
                        playerId = result.playerId,
                    ),
                )
            }

            // Resumen del partido para quien llama (tras escanear el QR).
            get("/{convocatoryId}/summary") {
                val convocatoryId = parseUuid(call.parameters["convocatoryId"], "convocatoryId")
                val requesterId = call.currentUserId()
                val s = service.summary(convocatoryId, requesterId)
                // Después de summary, que ya validó al participante. La temporada
                // es un añadido: si falla, el resumen de la capa 2 sale igual.
                val extras = try {
                    season.summaryExtras(convocatoryId, requesterId)
                } catch (e: Exception) {
                    log.warn("Resumen sin puntos ni racha para $convocatoryId: ${e.message}")
                    MatchSummaryExtras(points = null, streak = null, badges = null)
                }
                call.respond(
                    HttpStatusCode.OK,
                    MatchSummaryDto(
                        convocatoryId = convocatoryId.toString(),
                        validated = s.validated,
                        scannedAt = s.scannedAt,
                        scheduledAt = s.scheduledAt,
                        minutesBeforeStart = s.minutesBeforeStart,
                        format = s.format,
                        addressText = s.addressText,
                        totalMatches = s.totalMatches,
                        attendancePct = s.attendancePct,
                        points = extras.points?.toDto(),
                        streak = extras.streak?.toDto(),
                        badges = extras.badges?.toDto(),
                    ),
                )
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
