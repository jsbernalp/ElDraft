package com.eldraft.backend.routes

import com.eldraft.backend.plugins.currentUserId
import com.eldraft.backend.service.BadgeService
import com.eldraft.backend.service.BadgeView
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.koin.ktor.ext.get
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

// DTOs de las insignias (capa 3b). Las respuestas no llevan valores por defecto,
// igual que las de la temporada: así todos los campos viajan siempre.

/**
 * Una insignia del catálogo. `key`: debut | salvavidas | trotamundos |
 * recochero | puntual | muro | organizador_de_hierro | companero_de_oro |
 * madrugador. `progress` va acotado a `goal` (es la meta si ya se ganó).
 * `earnedAt` (hora local sin zona con segundos) y `convocatoryId` (el partido
 * con que se ganó) son null mientras no se gane. `seen`: la app ya la celebró.
 */
@Serializable
data class BadgeDto(
    val key: String,
    val goal: Int,
    val progress: Int,
    val earned: Boolean,
    val earnedAt: String?,
    val convocatoryId: String?,
    val seen: Boolean,
)

/** GET /me/badges: las 9, siempre en el orden del catálogo. */
@Serializable
data class BadgeListDto(val badges: List<BadgeDto>)

/** POST /me/badges/seen. Claves desconocidas se ignoran; la lista no puede ir vacía. */
@Serializable
data class MarkBadgesSeenRequest(val keys: List<String> = emptyList())

fun Route.badgeRoutes() {
    val service = application.get<BadgeService>()

    authenticate("firebase-auth") {
        // Insignias de quien llama, con avance.
        get("/me/badges") {
            val userId = call.currentUserId()
            call.respond(HttpStatusCode.OK, BadgeListDto(service.badges(userId).map { it.toDto() }))
        }

        // La app ya celebró estas insignias: no vuelve a mostrarlas como nuevas.
        post("/me/badges/seen") {
            val userId = call.currentUserId()
            val body = call.receive<MarkBadgesSeenRequest>()
            service.markSeen(userId, body.keys)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME

private fun BadgeView.toDto() = BadgeDto(
    key = key.key,
    goal = goal,
    progress = progress,
    earned = earned,
    earnedAt = earnedAt?.truncatedTo(ChronoUnit.SECONDS)?.format(DATE_TIME),
    convocatoryId = convocatoryId?.toString(),
    seen = seen,
)
