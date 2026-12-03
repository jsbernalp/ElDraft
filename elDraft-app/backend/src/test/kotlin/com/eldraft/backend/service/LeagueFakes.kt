package com.eldraft.backend.service

import com.eldraft.backend.repository.LeagueMemberRecord
import com.eldraft.backend.repository.LeagueRecord
import com.eldraft.backend.repository.LeagueRepository
import com.eldraft.backend.repository.LeagueTableEntry
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

// Fake en memoria de la liga (capa 3d). Imita el contrato de las consultas que
// usa LeagueService: candidatos (con ficha, puntos > 0 en la semana, sin grupo;
// en orden de primer punto e id), ventana de partidos, bordes de celda, la
// semántica de grupos de `assign` (llena hasta `max` y abre el número siguiente)
// y la del cierre (`closeLeague` no hace nada si el grupo ya cerró, no existe o
// los resultados no cubren exactamente a sus miembros).

/** Un grupo de la liga en el fake. */
internal data class FakeLeague(
    val id: UUID,
    val week: LocalDate,
    val zoneKey: String,
    val zoneName: String?,
    val division: LeagueDivision,
    val number: Int,
    var closed: Boolean,
    var closedAt: LocalDateTime? = null,
)

/** Un miembro de un grupo; los campos de cierre solo en grupos cerrados. */
internal data class FakeLeagueMember(
    val playerId: UUID,
    val week: LocalDate,
    val leagueId: UUID,
    val joinedAt: LocalDateTime,
    var divisionAfter: LeagueDivision? = null,
    var finalRank: Int? = null,
    var finalPoints: Int? = null,
    var outcome: LeagueOutcome? = null,
    var notifiedAt: LocalDateTime? = null,
    var seenAt: LocalDateTime? = null,
    val id: UUID = UUID.randomUUID(),
)

internal class FakeLeagueRepo : LeagueRepository() {
    /** Jugadores con ficha. */
    val profiles = mutableSetOf<UUID>()
    val leagues = mutableListOf<FakeLeague>()
    val members = mutableListOf<FakeLeagueMember>()

    /** Si no es null, `closeLeague` de ese grupo lanza (una caída a mitad del cierre). */
    var failClosing: UUID? = null

    /** Cuántas veces se llamó a `closeLeague` (incluidas las que no cerraron). */
    var closeCalls = 0
        private set

    /** Nombre y avatar por jugador; sin entrada, "Jugador" y sin avatar. */
    val names = mutableMapOf<UUID, Pair<String, String?>>()

    /** Si es true, `table` lanza (la liga caída, para probar el aislamiento en la temporada). */
    var broken = false

    /** Cada suma de puntos: jugador, semana, puntos y `awarded_at`. */
    private val points = mutableListOf<FakePointGrant>()

    private data class FakePointGrant(val playerId: UUID, val week: LocalDate, val points: Int, val at: LocalDateTime)

    /** Partidos con puntos base (uno por convocatoria) y quiénes los sumaron. */
    private val matches = mutableListOf<Pair<PointMatch, Set<UUID>>>()

    fun addPoints(playerId: UUID, points: Int, at: LocalDateTime) {
        this.points += FakePointGrant(playerId, SeasonCalendar.weekStartOf(at), points, at)
    }

    /** Un partido con puntos base para [players]; también les suma [points] en su semana. */
    fun addMatch(match: PointMatch, vararg players: UUID, points: Int = 10) {
        matches += match to players.toSet()
        players.forEach { addPoints(it, points, match.at) }
    }

    /** Una semana ya cerrada del jugador, de la que salió en [divisionAfter]. */
    fun closedWeek(playerId: UUID, week: LocalDate, divisionAfter: LeagueDivision) {
        val league = FakeLeague(
            UUID.randomUUID(), week, "0:0", null, divisionAfter, 1,
            closed = true, closedAt = SeasonCalendar.closeDueAt(week),
        )
        leagues += league
        members += FakeLeagueMember(
            playerId, week, league.id, week.atStartOfDay(), divisionAfter,
            outcome = LeagueOutcome.STAYED,
        )
    }

    /** Un grupo sin cerrar en [week]. */
    fun openLeague(week: LocalDate): FakeLeague =
        FakeLeague(UUID.randomUUID(), week, "0:0", null, LeagueDivision.BRONZE, 1, closed = false).also { leagues += it }

    fun leagueOf(playerId: UUID, week: LocalDate): FakeLeague? =
        memberOf(playerId, week)?.let { m -> leagues.first { it.id == m.leagueId } }

    fun memberOf(playerId: UUID, week: LocalDate): FakeLeagueMember? =
        members.firstOrNull { it.playerId == playerId && it.week == week }

    fun membersOf(league: FakeLeague): List<UUID> = members.filter { it.leagueId == league.id }.map { it.playerId }

    override fun candidatesToAssign(week: LocalDate): List<UUID> =
        points.filter { it.week == week }
            .groupBy { it.playerId }
            .filter { (playerId, grants) ->
                grants.sumOf { it.points } > 0 && playerId in profiles &&
                    members.none { it.playerId == playerId && it.week == week }
            }
            .entries
            .sortedWith(compareBy({ e -> e.value.minOf { it.at } }, { it.key.toString() }))
            .map { it.key }

    override fun lastDivision(playerId: UUID, before: LocalDate): LeagueDivision? =
        members.filter { it.playerId == playerId && it.week < before && it.divisionAfter != null }
            .maxByOrNull { it.week }
            ?.divisionAfter

    override fun hasUnclosedBefore(week: LocalDate): Boolean = leagues.any { it.week < week && !it.closed }

    override fun pointMatches(playerId: UUID, from: LocalDateTime): List<PointMatch> =
        matches.filter { (m, players) -> playerId in players && m.at >= from }.map { it.first }

    override fun cellMatches(bounds: GeoBox, from: LocalDateTime): List<PointMatch> =
        matches.map { it.first }.filter { m ->
            m.at >= from &&
                m.lat >= bounds.minLat && m.lat < bounds.maxLat &&
                m.lng >= bounds.minLng && m.lng < bounds.maxLng
        }

    override fun assign(
        playerId: UUID,
        week: LocalDate,
        zoneKey: String,
        zoneName: String?,
        division: LeagueDivision,
        max: Int,
        now: LocalDateTime,
    ): Boolean {
        require(max >= 1)
        if (members.any { it.playerId == playerId && it.week == week }) return false
        val combo = leagues.filter { it.week == week && it.zoneKey == zoneKey && it.division == division }
        val open = combo.filter { !it.closed }.sortedBy { it.number }.firstOrNull { membersOf(it).size < max }
        val league = open ?: FakeLeague(
            UUID.randomUUID(), week, zoneKey, zoneName, division,
            number = (combo.maxOfOrNull { it.number } ?: 0) + 1,
            closed = false,
        ).also { leagues += it }
        members += FakeLeagueMember(playerId, week, league.id, now)
        return true
    }

    override fun dueLeagues(week: LocalDate): List<LeagueRecord> =
        leagues.filter { it.week == week && !it.closed }
            .sortedWith(compareBy({ it.zoneKey }, { it.division.key }, { it.number }))
            .map { it.toRecord() }

    override fun openWeeks(): List<LocalDate> = leagues.filter { !it.closed }.map { it.week }.distinct().sorted()

    override fun hasClosed(week: LocalDate): Boolean = leagues.any { it.week == week && it.closed }

    override fun standings(leagueId: UUID, week: LocalDate): List<Standing> =
        members.filter { it.leagueId == leagueId }.map { m ->
            val grants = points.filter { it.playerId == m.playerId && it.week == week }
            Standing(
                playerId = m.playerId,
                points = grants.sumOf { it.points },
                lastAwardedAt = grants.maxOfOrNull { it.at },
                joinedAt = m.joinedAt,
            )
        }

    override fun table(leagueId: UUID, week: LocalDate): List<LeagueTableEntry> {
        check(!broken) { "liga caída" }
        return standings(leagueId, week).map {
            val (name, avatar) = names[it.playerId] ?: ("Jugador" to null)
            LeagueTableEntry(it, name, avatar)
        }
    }

    override fun weekPoints(playerId: UUID, week: LocalDate): Int {
        check(!broken) { "liga caída" }
        return points.filter { it.playerId == playerId && it.week == week }.sumOf { it.points }
    }

    override fun membership(playerId: UUID, week: LocalDate): LeagueMemberRecord? {
        check(!broken) { "liga caída" }
        return memberOf(playerId, week)?.toRecord()
    }

    override fun lastResult(playerId: UUID): LeagueMemberRecord? =
        members.filter { it.playerId == playerId && it.outcome != null }.maxByOrNull { it.week }?.toRecord()

    override fun markSeen(playerId: UUID, week: LocalDate, now: LocalDateTime): Boolean {
        val m = memberOf(playerId, week)?.takeIf { it.outcome != null && it.seenAt == null } ?: return false
        m.seenAt = now
        return true
    }

    override fun closeLeague(
        leagueId: UUID,
        results: List<LeagueResult>,
        points: Map<UUID, Int>,
        now: LocalDateTime,
    ): Boolean {
        closeCalls++
        if (leagueId == failClosing) error("se cayó el cierre del grupo $leagueId")
        val league = leagues.firstOrNull { it.id == leagueId } ?: return false
        if (league.closed) return false
        val inLeague = members.filter { it.leagueId == leagueId }
        if (inLeague.map { it.playerId }.toSet() != results.map { it.playerId }.toSet() || inLeague.size != results.size) {
            return false
        }
        results.forEach { r ->
            val m = inLeague.first { it.playerId == r.playerId }
            m.finalRank = r.position
            m.finalPoints = points[r.playerId] ?: 0
            m.outcome = r.outcome
            m.divisionAfter = r.divisionAfter
        }
        league.closed = true
        league.closedAt = now
        return true
    }

    override fun pendingPushes(closedSince: LocalDateTime): List<LeagueMemberRecord> =
        members.mapNotNull { m ->
            val league = leagues.first { it.id == m.leagueId }
            val closedAt = league.closedAt ?: return@mapNotNull null
            val notify = m.outcome == LeagueOutcome.PROMOTED || m.outcome == LeagueOutcome.DEMOTED
            if (closedAt < closedSince || !notify || m.notifiedAt != null) null else closedAt to m
        }
            .sortedWith(compareBy({ it.first }, { it.second.id.toString() }))
            .map { (_, m) -> m.toRecord() }

    override fun markNotified(memberId: UUID, now: LocalDateTime): Boolean {
        val m = members.firstOrNull { it.id == memberId && it.notifiedAt == null } ?: return false
        m.notifiedAt = now
        return true
    }

    private fun FakeLeague.toRecord() = LeagueRecord(
        id = id,
        weekStart = week,
        zoneKey = zoneKey,
        zoneName = zoneName,
        division = division,
        groupNumber = number,
        createdAt = week.atStartOfDay(),
        closedAt = closedAt,
    )

    private fun FakeLeagueMember.toRecord() = LeagueMemberRecord(
        id = id,
        league = leagues.first { it.id == leagueId }.toRecord(),
        playerId = playerId,
        weekStart = week,
        joinedAt = joinedAt,
        finalRank = finalRank,
        finalPoints = finalPoints,
        outcome = outcome,
        divisionAfter = divisionAfter,
        notifiedAt = notifiedAt,
        seenAt = seenAt,
    )
}
