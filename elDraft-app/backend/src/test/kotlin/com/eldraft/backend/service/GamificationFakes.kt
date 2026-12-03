package com.eldraft.backend.service

import com.eldraft.backend.notifications.FcmService
import com.eldraft.backend.repository.BadgeMatchRecord
import com.eldraft.backend.repository.BadgeRepository
import com.eldraft.backend.repository.CardRecord
import com.eldraft.backend.repository.CardRepository
import com.eldraft.backend.repository.EarnedBadgeRecord
import com.eldraft.backend.repository.QuestAssignment
import com.eldraft.backend.repository.QuestRecord
import com.eldraft.backend.repository.QuestRepository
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

    /** Mismo contrato que el índice único jugador+partido+motivo de `trust_points`. */
    fun insertIgnore(convocatoryId: UUID, awards: List<PointRow>) {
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

// ── Capa 3b: insignias y retos ───────────────────────────────────────────────

/** Lo que la capa 3b mira de una convocatoria además de lo de la 3a. */
internal data class FakeMatchInfo(
    val ambiente: String = "Competitivo",
    val lat: Double = 4.65,
    val lng: Double = -74.05,
)

/** La postulación aprobada de un jugador en un partido. */
internal data class FakePostulation(val position: String, val createdAt: LocalDateTime)

/** Una fila de `player_badges`. */
internal data class FakeBadge(
    val playerId: UUID,
    val key: String,
    val convocatoryId: UUID?,
    val earnedAt: LocalDateTime,
    val seenAt: LocalDateTime? = null,
)

/**
 * Insignias sobre los datos de [points]: un partido verificado es uno con filas
 * base en `trust_points`, igual que la consulta real.
 */
internal class FakeBadgeRepo(private val points: FakePointsRepo) : BadgeRepository() {
    val info = mutableMapOf<UUID, FakeMatchInfo>()
    /** (partido, jugador) → postulación aprobada. */
    val postulations = mutableMapOf<Pair<UUID, UUID>, FakePostulation>()
    val badges = mutableListOf<FakeBadge>()
    val baseMarkers = mutableMapOf<UUID, LocalDateTime>()
    val sportsmanshipMarkers = mutableMapOf<UUID, LocalDateTime>()

    /** Lanza una vez al marcar este partido (simula una caída entre award y markSettled). */
    var failMarkOn: UUID? = null

    /** True para que toda lectura lance (simula la tabla caída). */
    var broken = false

    /** Jugadores por los que se pidió verifiedMatches, en orden (para contar consultas). */
    val verifiedQueries = mutableListOf<UUID>()

    fun postulate(convocatoryId: UUID, playerId: UUID, position: String, at: LocalDateTime) {
        postulations[convocatoryId to playerId] = FakePostulation(position, at)
    }

    fun badgesOf(playerId: UUID) = badges.filter { it.playerId == playerId }

    private fun check() {
        if (broken) error("tabla de insignias caída")
    }

    private fun record(m: PointsMatchRecord) = BadgeMatchRecord(
        id = m.id,
        organizerId = m.organizerId,
        status = m.status,
        scheduledAt = m.scheduledAt,
        pointsSettledAt = m.pointsSettledAt,
        sportsmanshipSettledAt = m.sportsmanshipSettledAt,
        badgesSettledAt = baseMarkers[m.id],
        sportsmanshipBadgesSettledAt = sportsmanshipMarkers[m.id],
    )

    private val chronological = compareBy<BadgeMatchRecord>({ it.scheduledAt }, { it.id })

    override fun findMatch(convocatoryId: UUID): BadgeMatchRecord? {
        check()
        return points.matches[convocatoryId]?.let { record(it) }
    }

    override fun dueForBadges(since: LocalDateTime) =
        points.matches.values.map { record(it) }
            .filter { it.pointsSettledAt != null && it.badgesSettledAt == null && !it.scheduledAt.isBefore(since) }
            .sortedWith(chronological)

    override fun dueForSportsmanshipBadges(since: LocalDateTime) =
        points.matches.values.map { record(it) }
            .filter {
                it.sportsmanshipSettledAt != null && it.badgesSettledAt != null &&
                    it.sportsmanshipBadgesSettledAt == null && !it.scheduledAt.isBefore(since)
            }
            .sortedWith(chronological)

    override fun verifiedMatches(playerId: UUID, since: LocalDateTime): List<VerifiedMatch> {
        check()
        verifiedQueries += playerId
        return points.rows
            .filter { it.second.playerId == playerId && it.second.reason in PointReason.BASE }
            .map { it.first }
            .distinct()
            .mapNotNull { id ->
                val m = points.matches[id] ?: return@mapNotNull null
                if (m.scheduledAt.isBefore(since)) return@mapNotNull null
                val score = points.rows.firstOrNull {
                    it.first == id && it.second.playerId == playerId && it.second.reason == PointReason.SPORTSMANSHIP
                }?.second?.score
                verified(m, playerId, score)
            }
            .sortedWith(BadgeRules.CHRONOLOGICAL)
    }

    override fun candidateMatch(convocatoryId: UUID, playerId: UUID): VerifiedMatch? {
        check()
        val m = points.matches[convocatoryId] ?: return null
        return verified(m, playerId, null)
    }

    private fun verified(m: PointsMatchRecord, playerId: UUID, score: Double?): VerifiedMatch? {
        val firstScan = points.scans.filter { it.convocatoryId == m.id && it.playerId == playerId }.minOfOrNull { it.at }
            ?: return null
        val i = info[m.id] ?: FakeMatchInfo()
        val isOrganizer = m.organizerId == playerId
        val p = if (isOrganizer) null else postulations[m.id to playerId]
        return VerifiedMatch(
            convocatoryId = m.id,
            scheduledAt = m.scheduledAt,
            firstScanAt = firstScan,
            isOrganizer = isOrganizer,
            ambiente = i.ambiente,
            lat = i.lat,
            lng = i.lng,
            position = p?.position,
            postulatedAt = p?.createdAt,
            sportsmanshipScore = score,
        )
    }

    override fun earned(playerId: UUID): List<EarnedBadgeRecord> {
        check()
        return badges.filter { it.playerId == playerId }
            .sortedWith(compareBy({ it.earnedAt }, { it.key }))
            .map { EarnedBadgeRecord(it.key, it.convocatoryId, it.earnedAt, it.seenAt) }
    }

    override fun award(playerId: UUID, keys: Collection<BadgeKey>, convocatoryId: UUID, now: LocalDateTime): Set<BadgeKey> =
        keys.filterTo(linkedSetOf()) { key ->
            if (badges.any { it.playerId == playerId && it.key == key.key }) {
                false
            } else {
                badges += FakeBadge(playerId, key.key, convocatoryId, now)
                true
            }
        }

    override fun markSettled(convocatoryId: UUID, stage: EvaluationStage, now: LocalDateTime): Boolean {
        if (failMarkOn == convocatoryId) {
            failMarkOn = null
            throw IllegalStateException("caída entre award y markSettled")
        }
        val markers = if (stage == EvaluationStage.BASE) baseMarkers else sportsmanshipMarkers
        if (convocatoryId in markers) return false
        markers[convocatoryId] = now
        return true
    }

    override fun markSeen(playerId: UUID, keys: Collection<BadgeKey>, now: LocalDateTime): Int {
        var count = 0
        badges.replaceAll {
            if (it.playerId == playerId && it.seenAt == null && keys.any { k -> k.key == it.key }) {
                count++
                it.copy(seenAt = now)
            } else {
                it
            }
        }
        return count
    }
}

/** Retos en memoria; completar inserta los puntos en [points] (mismo contrato que la transacción real). */
internal class FakeQuestRepo(private val points: FakePointsRepo) : QuestRepository() {
    val rows = mutableListOf<QuestRecord>()

    /** Fija los retos de una semana antes de que el servicio los asigne (ensureAssigned no los pisa). */
    fun seed(playerId: UUID, weekStart: LocalDate, vararg keys: QuestKey) {
        ensureAssigned(
            playerId,
            weekStart,
            keys.map { QuestAssignment(it.tier.key, it.key, it.goal, QuestRules.points(it.tier)) },
            weekStart.atStartOfDay(),
        )
    }

    private val owners = mutableMapOf<UUID, UUID>()

    fun of(playerId: UUID, weekStart: LocalDate) =
        rows.filter { owners[it.id] == playerId && it.weekStart == weekStart }

    override fun assigned(playerId: UUID, weekStart: LocalDate) = of(playerId, weekStart)

    override fun ensureAssigned(playerId: UUID, weekStart: LocalDate, quests: List<QuestAssignment>, now: LocalDateTime) {
        quests.forEach { q ->
            if (of(playerId, weekStart).none { it.slot == q.slot }) {
                val id = UUID.randomUUID()
                owners[id] = playerId
                rows += QuestRecord(id, weekStart, q.slot, q.questKey, q.goal, q.points, null, null)
            }
        }
    }

    override fun complete(questId: UUID, convocatoryId: UUID, row: PointRow, now: LocalDateTime): Boolean {
        val i = rows.indexOfFirst { it.id == questId }
        if (i < 0 || rows[i].completedAt != null) return false
        rows[i] = rows[i].copy(completedAt = now, completedConvocatoryId = convocatoryId)
        points.insertIgnore(convocatoryId, listOf(row))
        return true
    }
}

// ── Capa 3c: tarjetas ────────────────────────────────────────────────────────

/**
 * `player_cards` en memoria, con el mismo contrato que la tabla real: único
 * jugador+partido+motivo, `active`/`activeFor` sin revocadas y con formato y
 * hora del partido (de [matchInfo]), en orden counts_from, issued_at.
 */
internal class FakeCardRepository : CardRepository() {
    val rows = mutableListOf<CardRecord>()

    /** Partido → (formato, hora), lo que trae el join con convocatories. */
    val matchInfo = mutableMapOf<UUID, Pair<String, LocalDateTime>>()

    /** Cada llamada a activeFor con los jugadores pedidos. */
    val activeForCalls = mutableListOf<Set<UUID>>()

    /** True para que toda operación lance (simula la tabla caída). */
    var broken = false

    private fun check() {
        if (broken) error("tabla de tarjetas caída")
    }

    /** Siembra una tarjeta tal cual, sin pasar por el servicio. */
    fun seed(
        playerId: UUID,
        reason: CardReason,
        countsFrom: LocalDateTime,
        issuedAt: LocalDateTime = countsFrom,
        convocatoryId: UUID = UUID.randomUUID(),
        revokedAt: LocalDateTime? = null,
        seenAt: LocalDateTime? = null,
    ): CardRecord {
        val card = CardRecord(UUID.randomUUID(), playerId, reason, convocatoryId, issuedAt, countsFrom, revokedAt, seenAt)
        rows += card
        return card
    }

    fun of(playerId: UUID) = rows.filter { it.playerId == playerId }

    override fun insertIgnore(
        playerId: UUID,
        convocatoryId: UUID,
        reason: CardReason,
        issuedAt: LocalDateTime,
        countsFrom: LocalDateTime,
    ): Boolean {
        check()
        if (rows.any { it.playerId == playerId && it.convocatoryId == convocatoryId && it.reason == reason }) return false
        rows += CardRecord(UUID.randomUUID(), playerId, reason, convocatoryId, issuedAt, countsFrom)
        return true
    }

    override fun byOrigin(convocatoryId: UUID, reason: CardReason): List<CardRecord> {
        check()
        return rows.filter { it.convocatoryId == convocatoryId && it.reason == reason }.sortedBy { it.issuedAt }
    }

    override fun setRevoked(ids: Collection<UUID>, at: LocalDateTime?): Int {
        check()
        var count = 0
        rows.replaceAll { if (it.id in ids) it.copy(revokedAt = at).also { count++ } else it }
        return count
    }

    override fun active(playerId: UUID): List<CardRecord> {
        check()
        return notRevoked { it.playerId == playerId }
    }

    override fun activeFor(playerIds: Collection<UUID>): List<CardRecord> {
        check()
        activeForCalls += playerIds.toSet()
        return notRevoked { it.playerId in playerIds }
    }

    override fun markSeen(playerId: UUID, ids: Collection<UUID>, now: LocalDateTime): Int {
        check()
        var count = 0
        rows.replaceAll {
            if (it.playerId == playerId && it.id in ids && it.seenAt == null) it.copy(seenAt = now).also { count++ } else it
        }
        return count
    }

    private fun notRevoked(filter: (CardRecord) -> Boolean): List<CardRecord> =
        rows.filter { it.revokedAt == null && filter(it) }
            .sortedWith(compareBy({ it.countsFrom }, { it.issuedAt }))
            .map { c ->
                val info = matchInfo[c.convocatoryId]
                c.copy(matchFormat = info?.first, matchScheduledAt = info?.second)
            }
}

/**
 * Anota cada aviso a las tarjetas, en orden, para comprobar que los services del
 * ciclo del partido llaman al hook justo donde detectan la falta.
 */
internal class RecordingCardHooks : CardHooks {
    data class AbsencesCall(val convocatoryId: UUID, val scheduledAt: LocalDateTime, val absentIds: Set<UUID>)
    data class NoShowCall(val convocatoryId: UUID, val organizerId: UUID, val scheduledAt: LocalDateTime)

    val lateCancels = mutableListOf<Pair<UUID, UUID>>()
    val lateWithdraws = mutableListOf<Pair<UUID, UUID>>()
    val absences = mutableListOf<AbsencesCall>()
    val noShows = mutableListOf<NoShowCall>()

    override fun onLateCancel(organizerId: UUID, convocatoryId: UUID) {
        lateCancels += organizerId to convocatoryId
    }

    override fun onLateWithdraw(playerId: UUID, convocatoryId: UUID) {
        lateWithdraws += playerId to convocatoryId
    }

    override fun onAbsencesDeclared(convocatoryId: UUID, scheduledAt: LocalDateTime, absentIds: Set<UUID>) {
        absences += AbsencesCall(convocatoryId, scheduledAt, absentIds.toSet())
    }

    override fun onOrganizerNoShow(convocatoryId: UUID, organizerId: UUID, scheduledAt: LocalDateTime) {
        noShows += NoShowCall(convocatoryId, organizerId, scheduledAt)
    }
}
