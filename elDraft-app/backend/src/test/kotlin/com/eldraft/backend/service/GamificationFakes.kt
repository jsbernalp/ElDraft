package com.eldraft.backend.service

import com.eldraft.backend.notifications.FcmService
import com.eldraft.backend.repository.AtRiskCandidate
import com.eldraft.backend.repository.PendingScan
import com.eldraft.backend.repository.PointLineRecord
import com.eldraft.backend.repository.PointRow
import com.eldraft.backend.repository.PointTotals
import com.eldraft.backend.repository.PointsMatchRecord
import com.eldraft.backend.repository.RaterScore
import com.eldraft.backend.repository.RatingsReceived
import com.eldraft.backend.repository.StreakRepository
import com.eldraft.backend.repository.StreakWeekRecord
import com.eldraft.backend.repository.TrustPointsRepository
import com.eldraft.backend.repository.UserRepository
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

// Fakes en memoria de la capa 3a, compartidos por los tests de puntos, racha y
// temporada. Imitan el contrato de cada consulta del repositorio real (filtros,
// orden, idempotencia) para probar los servicios sin base de datos.

internal val BOGOTA: ZoneId = ZoneId.of("America/Bogota")

internal fun clockAt(at: LocalDateTime): Clock = Clock.fixed(at.atZone(BOGOTA).toInstant(), BOGOTA)

/** Una nota de Deportividad: partido, quién califica, a quién y cuánto. */
internal data class FakeRating(val convocatoryId: UUID, val rater: UUID, val rated: UUID, val score: Int)

/** Un escaneo validado: partido, jugador y hora. */
internal data class FakeScan(val convocatoryId: UUID, val playerId: UUID, val at: LocalDateTime)

internal class FakePointsRepo(var since: LocalDateTime?) : TrustPointsRepository() {
    /** En orden de inserción, a propósito distinto del de inicio en algunos tests. */
    val matches = linkedMapOf<UUID, PointsMatchRecord>()
    val scans = mutableListOf<FakeScan>()
    /** Notas de Deportividad en orden de llegada. */
    val ratings = mutableListOf<FakeRating>()

    /** Califica a [rated] en el partido; sin [rater], cada nota viene de alguien distinto. */
    fun rate(convocatoryId: UUID, rated: UUID, score: Int, rater: UUID = UUID.randomUUID()) {
        ratings += FakeRating(convocatoryId, rater, rated, score)
    }
    /** Filas de trust_points: partido → fila. */
    val rows = mutableListOf<Pair<UUID, PointRow>>()

    fun addMatch(
        organizerId: UUID,
        scheduledAt: LocalDateTime,
        status: String = "active",
        id: UUID = UUID.randomUUID(),
    ): UUID {
        matches[id] = PointsMatchRecord(id, organizerId, status, scheduledAt, null, null)
        return id
    }

    fun scan(convocatoryId: UUID, playerId: UUID, at: LocalDateTime) {
        scans += FakeScan(convocatoryId, playerId, at)
    }

    fun pointsOf(convocatoryId: UUID, playerId: UUID): Map<PointReason, Int> =
        rows.filter { it.first == convocatoryId && it.second.playerId == playerId }
            .associate { it.second.reason to it.second.points }

    override fun pointsSince() = since

    override fun findMatch(convocatoryId: UUID) = matches[convocatoryId]

    override fun dueForSettlement(cutoff: LocalDateTime, since: LocalDateTime) =
        matches.values
            .filter { it.pointsSettledAt == null && !it.scheduledAt.isAfter(cutoff) && !it.scheduledAt.isBefore(since) }
            .sortedWith(compareBy({ it.scheduledAt }, { it.id }))

    override fun validatedAttendees(convocatoryId: UUID) =
        scans.filter { it.convocatoryId == convocatoryId }
            .groupBy { it.playerId }
            .map { (playerId, list) -> Attendee(playerId, list.minOf { it.at }) }

    override fun matchesWithBasePoints(playerId: UUID, date: LocalDate) =
        rows.filter { it.second.playerId == playerId && it.second.matchDate == date && it.second.reason in PointReason.BASE }
            .map { it.first }
            .distinct()
            .size

    override fun settleMatch(convocatoryId: UUID, awards: List<PointRow>, now: LocalDateTime): Boolean {
        val m = matches[convocatoryId] ?: return false
        if (m.pointsSettledAt != null) return false
        insertIgnore(convocatoryId, awards)
        matches[convocatoryId] = m.copy(pointsSettledAt = now)
        return true
    }

    override fun dueForSportsmanship(cutoff: LocalDateTime, since: LocalDateTime) =
        matches.values
            .filter {
                it.pointsSettledAt != null && it.sportsmanshipSettledAt == null &&
                    !it.scheduledAt.isAfter(cutoff) && !it.scheduledAt.isBefore(since)
            }
            .sortedWith(compareBy({ it.scheduledAt }, { it.id }))

    override fun sportsmanshipReceived(convocatoryId: UUID, playerId: UUID): RatingsReceived {
        // Misma reducción que el repositorio real: una nota por calificador.
        return RatingsReceived.firstPerRater(
            ratings.filter { it.convocatoryId == convocatoryId && it.rated == playerId }
                .map { RaterScore(it.rater, it.score) },
        )
    }

    override fun playersWithBasePoints(convocatoryId: UUID) =
        rows.filter { it.first == convocatoryId && it.second.reason in PointReason.BASE }
            .map { it.second.playerId }
            .distinct()

    override fun settleSportsmanship(convocatoryId: UUID, awards: List<PointRow>, now: LocalDateTime): Boolean {
        val m = matches[convocatoryId] ?: return false
        if (m.sportsmanshipSettledAt != null) return false
        insertIgnore(convocatoryId, awards)
        matches[convocatoryId] = m.copy(sportsmanshipSettledAt = now)
        return true
    }

    override fun pointsForMatch(convocatoryId: UUID, playerId: UUID) =
        rows.filter { it.first == convocatoryId && it.second.playerId == playerId }.map { it.toLine() }

    override fun totals(playerId: UUID, weekStart: LocalDate): PointTotals {
        val mine = rows.filter { it.second.playerId == playerId }
        return PointTotals(
            total = mine.sumOf { it.second.points },
            week = mine.filter { it.second.weekStart == weekStart }.sumOf { it.second.points },
        )
    }

    override fun recentLines(playerId: UUID, limit: Int) =
        rows.filter { it.second.playerId == playerId }
            .sortedByDescending { it.second.awardedAt }
            .take(limit)
            .map { it.toLine() }

    override fun pendingScans(playerId: UUID, since: LocalDateTime) =
        scans.filter { it.playerId == playerId }
            .groupBy { it.convocatoryId }
            .mapNotNull { (id, list) ->
                val m = matches[id] ?: return@mapNotNull null
                if (m.pointsSettledAt != null || m.status == "cancelled" || m.scheduledAt.isBefore(since)) return@mapNotNull null
                PendingScan(id, m.organizerId, m.scheduledAt, list.minOf { it.at })
            }

    private fun insertIgnore(convocatoryId: UUID, awards: List<PointRow>) {
        awards.forEach { a ->
            val exists = rows.any {
                it.first == convocatoryId && it.second.playerId == a.playerId && it.second.reason == a.reason
            }
            if (!exists) rows += convocatoryId to a
        }
    }

    private fun Pair<UUID, PointRow>.toLine() = PointLineRecord(
        convocatoryId = first,
        reason = second.reason.key,
        points = second.points,
        matchDate = second.matchDate,
        awardedAt = second.awardedAt,
        format = "Fútbol 5",
    )
}

/** Un escaneo para la racha: jugador, hora y si su partido se canceló. */
internal data class FakeStreakScan(val playerId: UUID, val at: LocalDateTime, val cancelled: Boolean = false)

internal class FakeStreakRepo : StreakRepository() {
    val profiles = linkedMapOf<UUID, StreakState>()
    val scans = mutableListOf<FakeStreakScan>()
    val weeks = linkedMapOf<Pair<UUID, LocalDate>, StreakStep>()
    /** semana → cerrada (false = empezó y no terminó). */
    val closures = linkedMapOf<LocalDate, Boolean>()
    val applied = mutableListOf<Pair<UUID, LocalDate>>()
    val pushes = mutableSetOf<Pair<UUID, LocalDate>>()
    val tokens = mutableMapOf<UUID, String>()

    /** Lanza una vez al aplicar a este jugador (simula una caída a mitad del cierre). */
    var failOn: UUID? = null

    /** True para evaluar a todas las fichas, y probar que el servicio decide por sí mismo. */
    var evaluateAll = false

    override fun closedWeeks() = closures.filterValues { it }.keys

    override fun startClosure(weekStart: LocalDate, now: LocalDateTime) {
        closures.putIfAbsent(weekStart, false)
    }

    override fun finishClosure(weekStart: LocalDate, now: LocalDateTime) {
        closures[weekStart] = true
    }

    override fun playersToEvaluate(
        weekStart: LocalDate,
        from: LocalDateTime,
        until: LocalDateTime,
        since: LocalDateTime,
    ): List<UUID> {
        val candidates = if (evaluateAll) {
            profiles.keys.toList()
        } else {
            profiles.filterValues { it.current > 0 }.keys +
                profiles.keys.filter { playedInWeek(it, from, until, since) }
        }
        return candidates.distinct().filterNot { (it to weekStart) in weeks }
    }

    override fun playedInWeek(playerId: UUID, from: LocalDateTime, until: LocalDateTime, since: LocalDateTime): Boolean {
        val lower = if (since.isAfter(from)) since else from
        return scans.any { it.playerId == playerId && !it.cancelled && !it.at.isBefore(lower) && it.at.isBefore(until) }
    }

    override fun applyWeek(playerId: UUID, weekStart: LocalDate, step: StreakStep, now: LocalDateTime): Boolean {
        if (failOn == playerId) {
            failOn = null
            throw IllegalStateException("caída a mitad del cierre")
        }
        if ((playerId to weekStart) in weeks) return false
        weeks[playerId to weekStart] = step
        profiles[playerId] = step.after
        applied += playerId to weekStart
        return true
    }

    override fun streakOf(playerId: UUID) = profiles[playerId]

    override fun recentWeeks(playerId: UUID, fromWeek: LocalDate) =
        weeks.filterKeys { it.first == playerId && !it.second.isBefore(fromWeek) }
            .map { (k, v) -> StreakWeekRecord(k.second, v.outcome.key) }
            .sortedBy { it.weekStart }

    override fun atRiskCandidates(from: LocalDateTime, until: LocalDateTime, since: LocalDateTime, today: LocalDate) =
        profiles.filter { (id, s) ->
            s.current >= 1 && !playedInWeek(id, from, until, since) && tokens[id] != null && (id to today) !in pushes
        }.map { (id, s) -> AtRiskCandidate(id, s.current, s.freezes) }

    override fun tryReservePush(userId: UUID, day: LocalDate, kind: String, now: LocalDateTime) =
        pushes.add(userId to day)
}

internal class FakeUsers(private val tokens: Map<UUID, String>) : UserRepository() {
    override fun getFcmToken(userId: UUID): String? = tokens[userId]
}

internal class FakeFcm : FcmService(serviceAccountPath = null) {
    val sent = mutableListOf<Triple<String?, String, Map<String, String>>>()
    override fun sendToToken(token: String?, title: String, body: String, data: Map<String, String>): Boolean {
        sent += Triple(token, title, data)
        return true
    }
}
