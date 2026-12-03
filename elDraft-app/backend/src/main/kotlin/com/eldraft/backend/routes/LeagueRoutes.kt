package com.eldraft.backend.routes

import com.eldraft.backend.plugins.currentUserId
import com.eldraft.backend.service.LeagueCurrent
import com.eldraft.backend.service.LeagueResultView
import com.eldraft.backend.service.LeagueService
import com.eldraft.backend.service.LeagueStandingView
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.koin.ktor.ext.get
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

// DTOs de la liga del barrio (capa 3d). Las respuestas no llevan valores por
// defecto: todos los campos viajan siempre.

/**
 * GET /leagues/current. `status`: active | not_joined | pending | outside_area.
 * `division`: LeagueDivision.key (bronze | silver | ... | diamond; ver LeagueRules)
 * de la del grupo si es active, y si no, la vigente. Fechas `yyyy-MM-dd` (Bogotá).
 * `promoteCount`/`demoteCount` ya van ajustados a la división (0 en Diamante /
 * 0 en Bronce). `standings` va vacía salvo en active, ordenada por `rank`.
 */
@Serializable
data class LeagueCurrentDto(
    val status: String,
    val division: String,
    val today: String,
    val weekStart: String,
    val weekEnd: String,
    val zoneName: String?,
    val minMembers: Int,
    val promoteCount: Int,
    val demoteCount: Int,
    val standings: List<LeagueStandingDto>,
    val lastResult: LeagueResultDto?,
)

@Serializable
data class LeagueStandingDto(
    val playerId: String,
    val name: String,
    val avatarUrl: String?,
    val points: Int,
    val rank: Int,
    val isMe: Boolean,
)

/** `outcome`: promoted | demoted | stayed | void. `seen`: la app ya lo celebró. */
@Serializable
data class LeagueResultDto(
    val weekStart: String,
    val outcome: String,
    val divisionBefore: String,
    val divisionAfter: String,
    val rank: Int?,
    val zoneName: String?,
    val seen: Boolean,
)

/** POST /leagues/result/seen. `weekStart` en `yyyy-MM-dd`; otro formato responde 400. */
@Serializable
data class MarkLeagueResultSeenRequest(val weekStart: String = "")

fun Route.leagueRoutes() {
    val service = application.get<LeagueService>()

    authenticate("firebase-auth") {
        // La liga de esta semana de quien llama: estado, tabla y último resultado.
        get("/leagues/current") {
            val userId = call.currentUserId()
            call.respond(HttpStatusCode.OK, service.current(userId).toDto())
        }

        // La app ya celebró el resultado de esa semana. Si es de otro jugador o de
        // una semana sin resultado cerrado, se ignora.
        post("/leagues/result/seen") {
            val userId = call.currentUserId()
            val body = call.receive<MarkLeagueResultSeenRequest>()
            service.markResultSeen(userId, parseDate(body.weekStart, "weekStart"))
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private val DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

private fun parseDate(raw: String, field: String): LocalDate =
    try {
        LocalDate.parse(raw, DATE)
    } catch (e: DateTimeParseException) {
        throw IllegalArgumentException("$field debe tener el formato yyyy-MM-dd")
    }

private fun LeagueCurrent.toDto() = LeagueCurrentDto(
    status = status.key,
    division = division.key,
    today = today.format(DATE),
    weekStart = weekStart.format(DATE),
    weekEnd = weekEnd.format(DATE),
    zoneName = zoneName,
    minMembers = minMembers,
    promoteCount = promoteCount,
    demoteCount = demoteCount,
    standings = standings.map { it.toDto() },
    lastResult = lastResult?.toDto(),
)

private fun LeagueStandingView.toDto() = LeagueStandingDto(
    playerId = playerId.toString(),
    name = name,
    avatarUrl = avatarUrl,
    points = points,
    rank = rank,
    isMe = isMe,
)

private fun LeagueResultView.toDto() = LeagueResultDto(
    weekStart = weekStart.format(DATE),
    outcome = outcome.key,
    divisionBefore = divisionBefore.key,
    divisionAfter = divisionAfter.key,
    rank = rank,
    zoneName = zoneName,
    seen = seen,
)
