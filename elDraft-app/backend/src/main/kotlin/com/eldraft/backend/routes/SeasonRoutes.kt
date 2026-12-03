package com.eldraft.backend.routes

import com.eldraft.backend.plugins.currentUserId
import com.eldraft.backend.repository.PointLineRecord
import com.eldraft.backend.service.CardService
import com.eldraft.backend.service.CardStanding
import com.eldraft.backend.service.DisciplineView
import com.eldraft.backend.service.MatchBadgesView
import com.eldraft.backend.service.MatchPointsView
import com.eldraft.backend.service.QuestView
import com.eldraft.backend.service.SeasonLeague
import com.eldraft.backend.service.SeasonService
import com.eldraft.backend.service.SeasonStreakView
import com.eldraft.backend.service.SeasonView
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

/**
 * Un reto de la semana (capa 3b). `slot`: easy | medium | hard; `key`: clave
 * del catálogo (play_1, early_1, play_2, new_venue_1, fair_play_1, play_3,
 * early_2, fair_play_2, new_venue_2); `progress` acotado a `goal`;
 * `completedAt`, hora local sin zona con segundos, o null si sigue abierto.
 */
@Serializable
data class QuestDto(
    val slot: String,
    val key: String,
    val goal: Int,
    val progress: Int,
    val points: Int,
    val completedAt: String?,
)

/**
 * GET /me/season. Fechas `yyyy-MM-dd`; `weeks` trae 8, la actual al final.
 * Capa 3b: `quests` (los 3 retos de la semana en curso, fácil → difícil),
 * `badgesEarned` de `badgesTotal`, y `unseenBadges`, las claves ganadas que la
 * app todavía no celebró (la más antigua primero).
 */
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
    val quests: List<QuestDto>,
    val badgesEarned: Int,
    val badgesTotal: Int,
    val unseenBadges: List<String>,
    /** Capa 3c. Null si la consulta de tarjetas falló (el cliente no muestra la sección). */
    val discipline: DisciplineDto? = null,
    /** Capa 3d. Null si la consulta de la liga falló (el cliente no muestra el bloque). */
    val league: SeasonLeagueDto? = null,
)

/**
 * Liga en "Tu temporada". `division`: LeagueDivision.key. `status`: active |
 * not_joined | pending | outside_area. `rank` y `members` solo con status
 * active (si no, null y 0). `unseenOutcome`: promoted | demoted sin celebrar.
 */
@Serializable
data class SeasonLeagueDto(
    val division: String,
    val status: String,
    val rank: Int?,
    val members: Int,
    val zoneName: String?,
    val unseenOutcome: String?,
)

/** Tarjetas activas (sin limpiar ni revocar) de quien llama, la más antigua primero. */
@Serializable
data class DisciplineDto(val cards: List<CardDto>)

/**
 * Una tarjeta activa (capa 3c). `color`: yellow | red; `reason`: late_cancel |
 * late_withdraw | no_show | organizer_no_show. `format` y `matchScheduledAt`
 * (hora local sin zona con segundos) son del partido que la originó, null si ya
 * no existe. `progress` de `goal`: partidos verificados que llevan para
 * limpiarla. `seen`: la app ya la mostró.
 */
@Serializable
data class CardDto(
    val id: String,
    val color: String,
    val reason: String,
    val convocatoryId: String,
    val format: String? = null,
    val matchScheduledAt: String? = null,
    val issuedAt: String,
    val progress: Int,
    val goal: Int,
    val seen: Boolean,
)

/** POST /me/cards/seen. Ids mal formados o de otro jugador se ignoran; la lista puede ir vacía. */
@Serializable
data class MarkCardsSeenRequest(val ids: List<String> = emptyList())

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

/**
 * Insignias del partido en el resumen (capa 3b). `status`: pending (aún no se
 * evalúan: `keys` son las que están en juego si el partido llega a 4) | awarded
 * (`keys` son las que se ganaron con este partido; puede venir vacía).
 */
@Serializable
data class MatchBadgesDto(
    val status: String,
    val keys: List<String>,
)

fun Route.seasonRoutes() {
    val service = application.get<SeasonService>()
    val cards = application.get<CardService>()

    authenticate("firebase-auth") {
        // "Tu temporada": puntos, racha y franja de semanas de quien llama.
        get("/me/season") {
            val userId = call.currentUserId()
            call.respond(HttpStatusCode.OK, service.season(userId).toDto())
        }

        // La app ya mostró estas tarjetas: no vuelve a presentarlas como nuevas.
        post("/me/cards/seen") {
            val userId = call.currentUserId()
            val body = call.receive<MarkCardsSeenRequest>()
            cards.markSeen(userId, body.ids)
            call.respond(HttpStatusCode.NoContent)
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
    quests = quests.map { it.toDto() },
    badgesEarned = badges.earned,
    badgesTotal = badges.total,
    unseenBadges = badges.unseen.map { it.key },
    discipline = discipline?.toDto(),
    league = league?.toDto(),
)

private fun SeasonLeague.toDto() = SeasonLeagueDto(
    division = division.key,
    status = status.key,
    rank = rank,
    members = members,
    zoneName = zoneName,
    unseenOutcome = unseenOutcome?.key,
)

private fun DisciplineView.toDto() = DisciplineDto(cards = cards.map { it.toDto() })

private fun CardStanding.toDto() = CardDto(
    id = card.id.toString(),
    color = card.reason.color.key,
    reason = card.reason.key,
    convocatoryId = card.convocatoryId.toString(),
    format = card.matchFormat,
    matchScheduledAt = card.matchScheduledAt?.truncatedTo(ChronoUnit.SECONDS)?.format(DATE_TIME),
    issuedAt = card.issuedAt.truncatedTo(ChronoUnit.SECONDS).format(DATE_TIME),
    progress = progress,
    goal = goal,
    seen = card.seenAt != null,
)

/** Compartido con las herramientas del perfil de pruebas (DevRoutes). */
internal fun QuestView.toDto() = QuestDto(
    slot = tier.key,
    key = key,
    goal = goal,
    progress = progress,
    points = points,
    completedAt = completedAt?.truncatedTo(ChronoUnit.SECONDS)?.format(DATE_TIME),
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

/** Compartido con el resumen del partido (AttendanceRoutes). */
internal fun MatchBadgesView.toDto() = MatchBadgesDto(
    status = status.key,
    keys = keys.map { it.key },
)
