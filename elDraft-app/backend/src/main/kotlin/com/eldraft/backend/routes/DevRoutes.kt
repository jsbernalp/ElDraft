package com.eldraft.backend.routes

import com.eldraft.backend.plugins.currentUserId
import com.eldraft.backend.service.CycleReport
import com.eldraft.backend.service.DevToolsService
import com.eldraft.backend.service.GamificationStep
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koin.ktor.ext.get
import java.time.format.DateTimeFormatter
import java.util.UUID

// Herramientas del PERFIL DE PRUEBAS. Plugins/Routing.kt solo monta estas rutas
// con GameRules.TESTING: sin el perfil, /api/v1/dev/* responde 404. Las
// respuestas no llevan valores por defecto (encodeDefaults=false): todos los
// campos viajan siempre. El contrato completo está en el README del backend.

/** Un paso del ciclo que lanzó. `step`: points | badges | sportsmanship | sportsmanship_badges | weeks | streak_reminders. */
@Serializable
data class CycleFailureDto(val step: String, val message: String)

/**
 * Lo que hizo una vuelta del ciclo. `pointsSettled`: partidos liquidados;
 * `badgesEvaluated`: partidos con insignias y retos evaluados;
 * `sportsmanshipSettled`: partidos con el compañerismo repartido;
 * `sportsmanshipBadgesEvaluated`: partidos con Compañero de oro y reto de
 * Deportividad evaluados; `leaguesClosed`: grupos de liga cerrados;
 * `leagueMembersAssigned`: jugadores metidos en un grupo de la semana;
 * `weeksClosed`: semanas de racha cerradas; `streakReminders`: avisos de
 * "racha en peligro" enviados; `leaguePushes`: avisos de ascenso o descenso
 * enviados. Un paso que falló cuenta 0 y aparece en `failures`.
 */
@Serializable
data class CycleReportDto(
    val pointsSettled: Int,
    val badgesEvaluated: Int,
    val sportsmanshipSettled: Int,
    val sportsmanshipBadgesEvaluated: Int,
    val leaguesClosed: Int,
    val leagueMembersAssigned: Int,
    val weeksClosed: Int,
    val streakReminders: Int,
    val leaguePushes: Int,
    val failures: List<CycleFailureDto>,
)

/** POST /dev/week/advance. `weeks` entre 1 y 8 (por defecto 1). */
@Serializable
data class DevWeekAdvanceRequest(val weeks: Int = 1)

/** `currentWeekStart`: lunes de la semana en curso (`yyyy-MM-dd`); `shiftedRows`: filas movidas. */
@Serializable
data class DevWeekAdvanceDto(
    val weeks: Int,
    val currentWeekStart: String,
    val shiftedRows: Int,
    val cycle: CycleReportDto,
)

/**
 * POST /dev/quests. `playerId`: por defecto quien llama. `keys`: los 3 retos
 * (uno por nivel, familias distintas, del catálogo); sin `keys` se sortea un
 * juego válido distinto del actual.
 */
@Serializable
data class DevQuestsRequest(val playerId: String? = null, val keys: List<String>? = null)

/** Los 3 retos de la semana en curso tras reemplazarlos, con la forma de `quests` de /me/season. */
@Serializable
data class DevQuestsDto(
    val playerId: String,
    val weekStart: String,
    val quests: List<QuestDto>,
)

/** POST /dev/attendance/scan. `playerId`: por defecto quien llama. Responde como /attendance/scan. */
@Serializable
data class DevScanRequest(val convocatoryId: String, val playerId: String? = null)

fun Route.devRoutes() {
    val service = application.get<DevToolsService>()

    authenticate("firebase-auth") {
        route("/dev") {
            // Una vuelta completa del ciclo de gamificación, ya.
            post("/gamification/run") {
                call.currentUserId()
                val report = withContext(Dispatchers.IO) { service.runCycle() }
                call.respond(HttpStatusCode.OK, report.toDto())
            }

            // "Pasar N semanas": mueve los datos al pasado y corre el ciclo.
            post("/week/advance") {
                call.currentUserId()
                val body = call.receiveJson(DevWeekAdvanceRequest())
                val result = withContext(Dispatchers.IO) { service.advanceWeeks(body.weeks) }
                call.respond(
                    HttpStatusCode.OK,
                    DevWeekAdvanceDto(
                        weeks = result.weeks,
                        currentWeekStart = result.currentWeekStart.format(DATE),
                        shiftedRows = result.shiftedRows,
                        cycle = result.cycle.toDto(),
                    ),
                )
            }

            // Reemplaza (o sortea) los 3 retos de la semana.
            post("/quests") {
                val callerId = call.currentUserId()
                val body = call.receiveJson(DevQuestsRequest())
                val playerId = body.playerId?.let { parseUuid(it, "playerId") }
                val result = service.replaceQuests(callerId, playerId, body.keys)
                call.respond(
                    HttpStatusCode.OK,
                    DevQuestsDto(
                        playerId = result.playerId.toString(),
                        weekStart = result.weekStart.format(DATE),
                        quests = result.quests.map { it.toDto() },
                    ),
                )
            }

            // Llegada sin QR, con las mismas reglas que el escaneo.
            post("/attendance/scan") {
                val callerId = call.currentUserId()
                val body = call.receiveJson<DevScanRequest>(default = null)
                val convocatoryId = parseUuid(body.convocatoryId, "convocatoryId")
                val playerId = body.playerId?.let { parseUuid(it, "playerId") }
                val result = service.registerArrival(callerId, convocatoryId, playerId)
                call.respond(
                    HttpStatusCode.OK,
                    ScanQrResponse(
                        validated = result.validated,
                        convocatoryId = result.convocatoryId,
                        playerId = result.playerId,
                    ),
                )
            }
        }
    }
}

private val DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

private val json = Json { ignoreUnknownKeys = true }

/**
 * Lee el cuerpo JSON sin exigir Content-Type (para curl a mano). Cuerpo vacío →
 * [default] (o 400 si no hay default); JSON inválido o un campo obligatorio que
 * falta → 400 con el motivo.
 */
private suspend inline fun <reified T : Any> ApplicationCall.receiveJson(default: T?): T {
    val text = receiveText()
    if (text.isBlank()) return default ?: throw IllegalArgumentException("Falta el cuerpo JSON")
    return try {
        json.decodeFromString<T>(text)
    } catch (e: SerializationException) {
        throw IllegalArgumentException("Cuerpo JSON inválido: ${e.message}")
    }
}

internal fun CycleReport.toDto() = CycleReportDto(
    pointsSettled = count(GamificationStep.POINTS),
    badgesEvaluated = count(GamificationStep.BADGES),
    sportsmanshipSettled = count(GamificationStep.SPORTSMANSHIP),
    sportsmanshipBadgesEvaluated = count(GamificationStep.SPORTSMANSHIP_BADGES),
    leaguesClosed = count(GamificationStep.LEAGUE_CLOSE),
    leagueMembersAssigned = count(GamificationStep.LEAGUE_ASSIGN),
    weeksClosed = count(GamificationStep.WEEKS),
    streakReminders = count(GamificationStep.STREAK_REMINDERS),
    leaguePushes = count(GamificationStep.LEAGUE_PUSHES),
    failures = failures.map { CycleFailureDto(step = it.step.key, message = it.message ?: "") },
)

private fun parseUuid(raw: String?, field: String): UUID {
    if (raw.isNullOrBlank()) throw IllegalArgumentException("Falta $field")
    return try {
        UUID.fromString(raw)
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException("$field no es un UUID válido")
    }
}
