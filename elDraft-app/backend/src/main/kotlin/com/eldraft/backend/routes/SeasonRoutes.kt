package com.eldraft.backend.routes

import com.eldraft.backend.plugins.currentUserId
import com.eldraft.backend.repository.PointLineRecord
import com.eldraft.backend.service.MatchPointsView
import com.eldraft.backend.service.SeasonService
import com.eldraft.backend.service.SeasonStreakView
import com.eldraft.backend.service.SeasonView
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.koin.ktor.ext.get
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

// DTOs de la temporada (capa 3a). Sin valores por defecto a propósito: el
// backend serializa con encodeDefaults=false, y un campo con default que valga
// eso no saldría por el cable. Así todos viajan siempre (los null, como null).

/**
 * Racha. `current`: semanas seguidas ya cerradas (la semana en curso no suma
 * hasta el cierre del lunes); `thisWeekPlayed`: si ya jugó esta semana.
 */
@Serializable
data class StreakDto(
    val current: Int,
    val best: Int,
    val freezes: Int,
    val maxFreezes: Int,
    val weeksPerFreeze: Int,
    val thisWeekPlayed: Boolean,
)

/** Una semana de la franja. `mark`: current | played | frozen | missed | none. */
@Serializable
data class SeasonWeekDto(
    val weekStart: String,
    val isoWeek: Int,
    val mark: String,
)

/**
 * Una línea de puntos otorgada. `reason`: attendance | early_arrival |
 * organized | sportsmanship. `matchDate` es `yyyy-MM-dd`; `awardedAt`, hora
 * local sin zona con segundos (`2026-11-30T17:51:14`).
 */
@Serializable
data class PointLineDto(
    val convocatoryId: String,
    val reason: String,
    val points: Int,
    val matchDate: String,
    val awardedAt: String,
    val format: String?,
)

/** GET /me/season. Fechas `yyyy-MM-dd`; `weeks` trae 8, la actual al final. */
@Serializable
data class SeasonDto(
    val totalPoints: Int,
    val weekPoints: Int,
    val pendingPoints: Int,
    val today: String,
    val weekStart: String,
    val weekEnd: String,
    val isoWeek: Int,
    val streak: StreakDto,
    val weeks: List<SeasonWeekDto>,
    val recentPoints: List<PointLineDto>,
)

@Serializable
data class MatchPointLineDto(val reason: String, val points: Int)

/**
 * Puntos del partido en el resumen. `status`: pending | awarded |
 * not_enough_players | daily_cap | cancelled. Con `pending`, `lines` es lo que
 * está en juego; `validatedCount` de `minAttendees` es el "Van N de 4".
 */
@Serializable
data class MatchPointsDto(
    val status: String,
    val lines: List<MatchPointLineDto>,
    val validatedCount: Int,
    val minAttendees: Int,
)

fun Route.seasonRoutes() {
    val service = application.get<SeasonService>()

    authenticate("firebase-auth") {
        // "Tu temporada": puntos, racha y franja de semanas de quien llama.
        get("/me/season") {
            val userId = call.currentUserId()
            call.respond(HttpStatusCode.OK, service.season(userId).toDto())
        }
    }
}

private val DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
private val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME

private fun SeasonView.toDto() = SeasonDto(
    totalPoints = totalPoints,
    weekPoints = weekPoints,
    pendingPoints = pendingPoints,
    today = today.format(DATE),
    weekStart = weekStart.format(DATE),
    weekEnd = weekEnd.format(DATE),
    isoWeek = isoWeek,
    streak = streak.toDto(),
    weeks = weeks.map { SeasonWeekDto(weekStart = it.weekStart.format(DATE), isoWeek = it.isoWeek, mark = it.mark.key) },
    recentPoints = recentPoints.map { it.toDto() },
)

private fun PointLineRecord.toDto() = PointLineDto(
    convocatoryId = convocatoryId.toString(),
    reason = reason,
    points = points,
    matchDate = matchDate.format(DATE),
    awardedAt = awardedAt.truncatedTo(ChronoUnit.SECONDS).format(DATE_TIME),
    format = format,
)

/** Compartido con el resumen del partido (AttendanceRoutes). */
internal fun SeasonStreakView.toDto() = StreakDto(
    current = current,
    best = best,
    freezes = freezes,
    maxFreezes = maxFreezes,
    weeksPerFreeze = weeksPerFreeze,
    thisWeekPlayed = thisWeekPlayed,
)

/** Compartido con el resumen del partido (AttendanceRoutes). */
internal fun MatchPointsView.toDto() = MatchPointsDto(
    status = status.key,
    lines = lines.map { MatchPointLineDto(reason = it.reason, points = it.points) },
    validatedCount = validatedCount,
    minAttendees = minAttendees,
)
