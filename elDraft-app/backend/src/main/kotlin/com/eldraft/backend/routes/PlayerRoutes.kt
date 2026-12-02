package com.eldraft.backend.routes

import com.eldraft.backend.plugins.currentUserId
import com.eldraft.backend.repository.PlayerProfileRecord
import com.eldraft.backend.repository.ProfileUpsert
import com.eldraft.backend.service.BadgeService
import com.eldraft.backend.service.CardService
import com.eldraft.backend.service.PlayerService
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

/**
 * Ficha técnica (El Cromo). `badges` (capa 3b): claves de las insignias ganadas,
 * la más antigua primero; vacía si no tiene o si falló la consulta. `cards`
 * (capa 3c): colores (yellow | red) de sus tarjetas activas, la más antigua
 * primero. La ficha es pública: solo viajan colores, ni motivo ni partido.
 */
@Serializable
data class PlayerProfileDto(
    val userId: String,
    val positionPrimary: String,
    val positionSecondary: String? = null,
    val dominantFoot: String,
    val height: Int? = null,
    val build: String? = null,
    val speedRating: Int = 0,
    val precisionRating: Int = 0,
    val attendancePct: Double = 100.0,
    val skillScore: Double = 5.0,
    val sportsmanshipScore: Double = 5.0,
    val responsibilityScore: Double = 5.0,
    val totalMatches: Int = 0,
    val badges: List<String> = emptyList(),
    val cards: List<String> = emptyList(),
)

/** Cuerpo para crear/actualizar la ficha técnica. */
@Serializable
data class UpdateProfileRequest(
    val positionPrimary: String,
    val positionSecondary: String? = null,
    val dominantFoot: String,
    val height: Int? = null,
    val build: String? = null
)

private val log = LoggerFactory.getLogger("PlayerRoutes")

fun Route.playerRoutes() {
    val playerService = application.get<PlayerService>()
    val badgeService = application.get<BadgeService>()
    val cardService = application.get<CardService>()

    // Las insignias son un añadido del Cromo: si fallan, la ficha sale igual.
    fun badgesOf(userId: UUID): List<String> = try {
        badgeService.earnedKeys(userId).map { it.key }
    } catch (e: Exception) {
        log.warn("Cromo sin insignias para $userId: ${e.message}")
        emptyList()
    }

    // Igual las tarjetas: solo colores, y si fallan, ninguna.
    fun cardsOf(userId: UUID): List<String> = try {
        cardService.activeColors(listOf(userId))[userId].orEmpty().map { it.key }
    } catch (e: Exception) {
        log.warn("Cromo sin tarjetas para $userId: ${e.message}")
        emptyList()
    }

    route("/players") {
        // Ficha técnica pública de un jugador (El Cromo). No requiere ser el dueño.
        get("/{id}/profile") {
            val id = parseUuid(call.parameters["id"])
            val profile = playerService.getProfile(id)
                ?: throw NoSuchElementException("El jugador no tiene ficha técnica")
            call.respond(HttpStatusCode.OK, profile.toDto(badgesOf(id), cardsOf(id)))
        }

        authenticate("firebase-auth") {
            // Solo el dueño puede editar su propia ficha técnica.
            put("/{id}/profile") {
                val pathId = parseUuid(call.parameters["id"])
                val authUid = call.currentUserId()
                if (pathId != authUid) {
                    return@put call.respond(
                        HttpStatusCode.Forbidden,
                        mapOf("code" to "FORBIDDEN", "message" to "No puedes editar la ficha de otro jugador")
                    )
                }

                val body = call.receive<UpdateProfileRequest>()

                // La validación vive en PlayerService.upsertProfile.
                val saved = playerService.upsertProfile(
                    authUid,
                    ProfileUpsert(
                        positionPrimary = body.positionPrimary,
                        positionSecondary = body.positionSecondary,
                        dominantFoot = body.dominantFoot,
                        height = body.height,
                        build = body.build
                    )
                )
                // Con sus insignias: el cliente reemplaza el Cromo con esta respuesta.
                call.respond(HttpStatusCode.OK, saved.toDto(badgesOf(authUid), cardsOf(authUid)))
            }
        }
    }
}

private fun parseUuid(raw: String?): UUID {
    if (raw.isNullOrBlank()) throw IllegalArgumentException("Falta el id del jugador")
    return try {
        UUID.fromString(raw)
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException("El id del jugador no es un UUID válido")
    }
}

private fun PlayerProfileRecord.toDto(badges: List<String>, cards: List<String>) = PlayerProfileDto(
    userId = userId.toString(),
    positionPrimary = positionPrimary,
    positionSecondary = positionSecondary,
    dominantFoot = dominantFoot,
    height = height,
    build = build,
    speedRating = speedRating,
    precisionRating = precisionRating,
    attendancePct = attendancePct,
    skillScore = skillScore,
    sportsmanshipScore = sportsmanshipScore,
    responsibilityScore = responsibilityScore,
    totalMatches = totalMatches,
    badges = badges,
    cards = cards,
)
