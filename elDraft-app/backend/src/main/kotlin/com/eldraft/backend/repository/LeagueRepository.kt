package com.eldraft.backend.repository

import com.eldraft.backend.db.tables.ConvocatoriesTable
import com.eldraft.backend.db.tables.LeagueMembersTable
import com.eldraft.backend.db.tables.LeaguesTable
import com.eldraft.backend.db.tables.PlayerProfilesTable
import com.eldraft.backend.db.tables.TrustPointsTable
import com.eldraft.backend.db.tables.UsersTable
import com.eldraft.backend.service.GeoBox
import com.eldraft.backend.service.LeagueDivision
import com.eldraft.backend.service.LeagueOutcome
import com.eldraft.backend.service.LeagueResult
import com.eldraft.backend.service.PointMatch
import com.eldraft.backend.service.PointReason
import com.eldraft.backend.service.Standing
import org.jetbrains.exposed.dao.id.EntityID
import org.jetbrains.exposed.sql.JoinType
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.count
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.insertIgnoreAndGetId
import org.jetbrains.exposed.sql.max
import org.jetbrains.exposed.sql.min
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.sum
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/** Un grupo de la liga: semana + zona + división + número de grupo. */
data class LeagueRecord(
    val id: UUID,
    val weekStart: LocalDate,
    val zoneKey: String,
    val zoneName: String?,
    val division: LeagueDivision,
    val groupNumber: Int,
    val createdAt: LocalDateTime,
    val closedAt: LocalDateTime?,
)

/**
 * Un jugador en su grupo de la semana, con el grupo. Los campos `final*`,
 * [outcome] y [divisionAfter] son null hasta que el grupo cierra.
 */
data class LeagueMemberRecord(
    val id: UUID,
    val league: LeagueRecord,
    val playerId: UUID,
    val weekStart: LocalDate,
    val joinedAt: LocalDateTime,
    val finalRank: Int?,
    val finalPoints: Int?,
    val outcome: LeagueOutcome?,
    val divisionAfter: LeagueDivision?,
    val notifiedAt: LocalDateTime?,
    val seenAt: LocalDateTime?,
)

/** Una fila de la tabla del grupo: los puntos de la semana más el nombre y la foto del jugador. */
data class LeagueTableEntry(val standing: Standing, val name: String, val avatarUrl: String?)

/**
 * Acceso a datos de la liga del barrio (capa 3d). Clase y métodos `open` para
 * que los tests de servicio la sustituyan sin base de datos.
 */
open class LeagueRepository {

    /**
     * Jugadores con ficha, con puntos > 0 en la semana [week] y sin grupo esa
     * semana. Orden: el que primero sumó puntos en la semana, luego id (que la
     * asignación no dependa del orden de las filas).
     */
    open fun candidatesToAssign(week: LocalDate): List<UUID> = transaction {
        val total = TrustPointsTable.points.sum()
        val firstAwarded = TrustPointsTable.awardedAt.min()
        val assigned = LeagueMembersTable.select(LeagueMembersTable.playerId)
            .where { LeagueMembersTable.weekStart eq week }
        TrustPointsTable
            .join(PlayerProfilesTable, JoinType.INNER, TrustPointsTable.playerId, PlayerProfilesTable.userId)
            .select(TrustPointsTable.playerId, total, firstAwarded)
            .where { (TrustPointsTable.weekStart eq week) and (TrustPointsTable.playerId notInSubQuery assigned) }
            .groupBy(TrustPointsTable.playerId)
            .having { total greater 0 }
            .orderBy(firstAwarded to SortOrder.ASC, TrustPointsTable.playerId to SortOrder.ASC)
            .map { it[TrustPointsTable.playerId].value }
    }

    /**
     * División con la que el jugador salió de su última semana cerrada anterior
     * a [before] (`division_after`). null si no tiene ninguna: el servicio usa Bronce.
     */
    open fun lastDivision(playerId: UUID, before: LocalDate): LeagueDivision? = transaction {
        LeagueMembersTable.select(LeagueMembersTable.divisionAfter)
            .where {
                (LeagueMembersTable.playerId eq playerId) and
                    (LeagueMembersTable.weekStart less before) and
                    LeagueMembersTable.divisionAfter.isNotNull()
            }
            .orderBy(LeagueMembersTable.weekStart to SortOrder.DESC)
            .limit(1)
            .singleOrNull()
            ?.get(LeagueMembersTable.divisionAfter)
            ?.let(LeagueDivision::fromKey)
    }

    /** True si queda algún grupo de una semana anterior a [week] sin cerrar. */
    open fun hasUnclosedBefore(week: LocalDate): Boolean = transaction {
        LeaguesTable.select(LeaguesTable.id)
            .where { (LeaguesTable.weekStart less week) and LeaguesTable.closedAt.isNull() }
            .limit(1)
            .any()
    }

    /**
     * Partidos (uno por convocatoria) que le dieron puntos base al jugador y
     * empezaron desde [from], con el lugar y la hora de la convocatoria.
     */
    open fun pointMatches(playerId: UUID, from: LocalDateTime): List<PointMatch> = transaction {
        matchesQuery()
            .where {
                (TrustPointsTable.playerId eq playerId) and
                    (TrustPointsTable.reason inList BASE_KEYS) and
                    (ConvocatoriesTable.scheduledAt greaterEq from)
            }
            .withDistinct()
            .map { it.toPointMatch() }
            .sortedBy { it.at }
    }

    /**
     * Partidos con puntos base de cualquier jugador (uno por convocatoria) que
     * empezaron desde [from] y caen en [bounds]. Bordes inferiores incluidos y
     * superiores excluidos, igual que LeagueRules.cellOf.
     */
    open fun cellMatches(bounds: GeoBox, from: LocalDateTime): List<PointMatch> = transaction {
        matchesQuery()
            .where {
                (TrustPointsTable.reason inList BASE_KEYS) and
                    (ConvocatoriesTable.scheduledAt greaterEq from) and
                    (ConvocatoriesTable.locationLat greaterEq bounds.minLat) and
                    (ConvocatoriesTable.locationLat less bounds.maxLat) and
                    (ConvocatoriesTable.locationLng greaterEq bounds.minLng) and
                    (ConvocatoriesTable.locationLng less bounds.maxLng)
            }
            .withDistinct()
            .map { it.toPointMatch() }
            .sortedBy { it.at }
    }

    /**
     * Mete al jugador en un grupo de ([week], [zoneKey], [division]) en UNA
     * transacción: bloquea (forUpdate) los grupos abiertos de esa combinación y
     * toma el primero, por número, con menos de [max] miembros; si no hay, crea
     * el número siguiente (con [zoneName]). El miembro entra con insertIgnore
     * sobre el índice único jugador+semana. False si ya tenía grupo esa semana
     * (o si no se pudo ubicar tras varios intentos por carreras: la próxima
     * pasada lo vuelve a intentar, porque sigue siendo candidato).
     */
    open fun assign(
        playerId: UUID,
        week: LocalDate,
        zoneKey: String,
        zoneName: String?,
        division: LeagueDivision,
        max: Int,
        now: LocalDateTime,
    ): Boolean = transaction {
        require(max >= 1) { "max debe ser al menos 1" }
        if (memberExists(playerId, week)) return@transaction false
        repeat(ASSIGN_ATTEMPTS) {
            val open = openGroupWithRoom(week, zoneKey, division, max)
            // Si otro creó el mismo número a la vez, insertIgnore no inserta:
            // se vuelve a buscar (en READ COMMITTED ya se ve su grupo).
            val leagueId = open ?: createGroup(week, zoneKey, zoneName, division, now) ?: return@repeat
            val inserted = LeagueMembersTable.insertIgnore {
                it[LeagueMembersTable.leagueId] = leagueId
                it[LeagueMembersTable.playerId] = playerId
                it[weekStart] = week
                it[joinedAt] = now
            }.insertedCount == 1
            // El mismo jugador entró por otra vía mientras tanto: no dejar un grupo vacío.
            if (!inserted && open == null) LeaguesTable.deleteWhere { LeaguesTable.id eq leagueId }
            return@transaction inserted
        }
        false
    }

    /** Grupos sin cerrar de la semana [week], en orden zona, división, número. */
    open fun dueLeagues(week: LocalDate): List<LeagueRecord> = transaction {
        LeaguesTable.selectAll()
            .where { (LeaguesTable.weekStart eq week) and LeaguesTable.closedAt.isNull() }
            .orderBy(
                LeaguesTable.zoneKey to SortOrder.ASC,
                LeaguesTable.division to SortOrder.ASC,
                LeaguesTable.groupNumber to SortOrder.ASC,
            )
            .map { it.toLeague() }
    }

    /** True si algún grupo de la semana [week] ya cerró (su cierre está en curso o terminó). */
    open fun hasClosed(week: LocalDate): Boolean = transaction {
        LeaguesTable.select(LeaguesTable.id)
            .where { (LeaguesTable.weekStart eq week) and LeaguesTable.closedAt.isNotNull() }
            .limit(1)
            .any()
    }

    /** Semanas con algún grupo sin cerrar, de la más antigua a la más reciente. */
    open fun openWeeks(): List<LocalDate> = transaction {
        LeaguesTable.select(LeaguesTable.weekStart)
            .where { LeaguesTable.closedAt.isNull() }
            .withDistinct()
            .orderBy(LeaguesTable.weekStart to SortOrder.ASC)
            .map { it[LeaguesTable.weekStart] }
    }

    /**
     * Los miembros del grupo [leagueId] con sus puntos de la semana [week]
     * (suma de `trust_points` y su `awarded_at` más tardío; 0 y null si no sumó).
     */
    open fun standings(leagueId: UUID, week: LocalDate): List<Standing> = transaction {
        val members = LeagueMembersTable.select(LeagueMembersTable.playerId, LeagueMembersTable.joinedAt)
            .where { LeagueMembersTable.leagueId eq leagueId }
            .map { it[LeagueMembersTable.playerId].value to it[LeagueMembersTable.joinedAt] }
        if (members.isEmpty()) return@transaction emptyList()
        val total = TrustPointsTable.points.sum()
        val last = TrustPointsTable.awardedAt.max()
        val ids = members.map { EntityID(it.first, UsersTable) }
        val points = TrustPointsTable.select(TrustPointsTable.playerId, total, last)
            .where { (TrustPointsTable.weekStart eq week) and (TrustPointsTable.playerId inList ids) }
            .groupBy(TrustPointsTable.playerId)
            .associate { it[TrustPointsTable.playerId].value to ((it[total] ?: 0) to it[last]) }
        members.map { (playerId, joinedAt) ->
            val (sum, lastAwarded) = points[playerId] ?: (0 to null)
            Standing(playerId = playerId, points = sum, lastAwardedAt = lastAwarded, joinedAt = joinedAt)
        }
    }

    /**
     * La tabla del grupo [leagueId] en la semana [week]: [standings] con el
     * nombre y el avatar de cada jugador. Sin orden: lo pone LeagueRules.rank.
     */
    open fun table(leagueId: UUID, week: LocalDate): List<LeagueTableEntry> = transaction {
        val rows = standings(leagueId, week)
        if (rows.isEmpty()) return@transaction emptyList()
        val users = UsersTable.select(UsersTable.id, UsersTable.name, UsersTable.avatarUrl)
            .where { UsersTable.id inList rows.map { EntityID(it.playerId, UsersTable) } }
            .associate { it[UsersTable.id].value to (it[UsersTable.name] to it[UsersTable.avatarUrl]) }
        rows.map { s ->
            val (name, avatar) = users[s.playerId] ?: ("" to null)
            LeagueTableEntry(s, name, avatar)
        }
    }

    /** Puntos que el jugador suma en la semana [week] (0 si no tiene). */
    open fun weekPoints(playerId: UUID, week: LocalDate): Int = transaction {
        val total = TrustPointsTable.points.sum()
        TrustPointsTable.select(total)
            .where { (TrustPointsTable.playerId eq playerId) and (TrustPointsTable.weekStart eq week) }
            .singleOrNull()?.get(total) ?: 0
    }

    /**
     * Cierra el grupo en UNA transacción: bloquea su fila (forUpdate), escribe
     * puesto, puntos finales ([points], 0 si falta), resultado y división de
     * salida de cada miembro y marca `closed_at`. False si ya estaba cerrado, si
     * no existe o si [results] no cubre exactamente a sus miembros (cambiaron
     * entre la lectura y el cierre: la próxima pasada recalcula).
     */
    open fun closeLeague(
        leagueId: UUID,
        results: List<LeagueResult>,
        points: Map<UUID, Int>,
        now: LocalDateTime,
    ): Boolean = transaction {
        val row = LeaguesTable.select(LeaguesTable.closedAt)
            .where { LeaguesTable.id eq leagueId }
            .forUpdate()
            .singleOrNull() ?: return@transaction false
        if (row[LeaguesTable.closedAt] != null) return@transaction false
        val members = LeagueMembersTable.select(LeagueMembersTable.playerId)
            .where { LeagueMembersTable.leagueId eq leagueId }
            .map { it[LeagueMembersTable.playerId].value }
            .toSet()
        if (members != results.map { it.playerId }.toSet() || members.size != results.size) return@transaction false
        results.forEach { r ->
            LeagueMembersTable.update({
                (LeagueMembersTable.leagueId eq leagueId) and (LeagueMembersTable.playerId eq r.playerId)
            }) {
                it[finalRank] = r.position
                it[finalPoints] = points[r.playerId] ?: 0
                it[outcome] = r.outcome.key
                it[divisionAfter] = r.divisionAfter.key
            }
        }
        LeaguesTable.update({ LeaguesTable.id eq leagueId }) { it[closedAt] = now }
        true
    }

    /** El grupo del jugador en la semana [week], o null si no tiene. */
    open fun membership(playerId: UUID, week: LocalDate): LeagueMemberRecord? = transaction {
        membersQuery()
            .where { (LeagueMembersTable.playerId eq playerId) and (LeagueMembersTable.weekStart eq week) }
            .singleOrNull()
            ?.toMember()
    }

    /** El último resultado cerrado del jugador (la semana más reciente con `outcome`), o null. */
    open fun lastResult(playerId: UUID): LeagueMemberRecord? = transaction {
        membersQuery()
            .where { (LeagueMembersTable.playerId eq playerId) and LeagueMembersTable.outcome.isNotNull() }
            .orderBy(LeagueMembersTable.weekStart to SortOrder.DESC)
            .limit(1)
            .singleOrNull()
            ?.toMember()
    }

    /**
     * Marca como visto el resultado del jugador en la semana [week]: solo si ya
     * está cerrado y no se había visto. True si marcó.
     */
    open fun markSeen(playerId: UUID, week: LocalDate, now: LocalDateTime): Boolean = transaction {
        LeagueMembersTable.update({
            (LeagueMembersTable.playerId eq playerId) and
                (LeagueMembersTable.weekStart eq week) and
                LeagueMembersTable.outcome.isNotNull() and
                LeagueMembersTable.seenAt.isNull()
        }) { it[seenAt] = now } > 0
    }

    /**
     * Ascensos y descensos de grupos cerrados desde [closedSince] que todavía no
     * se avisaron, en orden de cierre.
     */
    open fun pendingPushes(closedSince: LocalDateTime): List<LeagueMemberRecord> = transaction {
        membersQuery()
            .where {
                (LeaguesTable.closedAt greaterEq closedSince) and
                    (LeagueMembersTable.outcome inList PUSH_OUTCOMES) and
                    LeagueMembersTable.notifiedAt.isNull()
            }
            .orderBy(LeaguesTable.closedAt to SortOrder.ASC, LeagueMembersTable.id to SortOrder.ASC)
            .map { it.toMember() }
    }

    /** Marca el aviso del miembro solo si no estaba marcado. True si lo marcó esta llamada. */
    open fun markNotified(memberId: UUID, now: LocalDateTime): Boolean = transaction {
        LeagueMembersTable.update({
            (LeagueMembersTable.id eq memberId) and LeagueMembersTable.notifiedAt.isNull()
        }) { it[notifiedAt] = now } > 0
    }

    // --- Dentro de la transacción de quien llama ---

    private fun memberExists(playerId: UUID, week: LocalDate): Boolean =
        LeagueMembersTable.select(LeagueMembersTable.id)
            .where { (LeagueMembersTable.playerId eq playerId) and (LeagueMembersTable.weekStart eq week) }
            .limit(1)
            .any()

    /** Bloquea los grupos abiertos de la combinación y devuelve el primero con cupo. */
    private fun openGroupWithRoom(week: LocalDate, zoneKey: String, division: LeagueDivision, max: Int): UUID? {
        val open = LeaguesTable.select(LeaguesTable.id)
            .where {
                (LeaguesTable.weekStart eq week) and
                    (LeaguesTable.zoneKey eq zoneKey) and
                    (LeaguesTable.division eq division.key) and
                    LeaguesTable.closedAt.isNull()
            }
            .orderBy(LeaguesTable.groupNumber to SortOrder.ASC)
            .forUpdate()
            .map { it[LeaguesTable.id] }
        if (open.isEmpty()) return null
        val count = LeagueMembersTable.id.count()
        val sizes = LeagueMembersTable.select(LeagueMembersTable.leagueId, count)
            .where { LeagueMembersTable.leagueId inList open }
            .groupBy(LeagueMembersTable.leagueId)
            .associate { it[LeagueMembersTable.leagueId] to it[count] }
        return open.firstOrNull { (sizes[it] ?: 0L) < max }?.value
    }

    /** Crea el grupo con el número siguiente (contando también los cerrados). Null si otro lo creó antes. */
    private fun createGroup(
        week: LocalDate,
        zoneKey: String,
        zoneName: String?,
        division: LeagueDivision,
        now: LocalDateTime,
    ): UUID? {
        val top = LeaguesTable.groupNumber.max()
        val next = (
            LeaguesTable.select(top)
                .where {
                    (LeaguesTable.weekStart eq week) and
                        (LeaguesTable.zoneKey eq zoneKey) and
                        (LeaguesTable.division eq division.key)
                }
                .single()[top] ?: 0
            ) + 1
        return LeaguesTable.insertIgnoreAndGetId {
            it[weekStart] = week
            it[LeaguesTable.zoneKey] = zoneKey
            it[LeaguesTable.zoneName] = zoneName
            it[LeaguesTable.division] = division.key
            it[groupNumber] = next
            it[createdAt] = now
        }?.value
    }

    private fun matchesQuery() =
        TrustPointsTable
            .join(ConvocatoriesTable, JoinType.INNER, TrustPointsTable.convocatoryId, ConvocatoriesTable.id)
            .select(
                ConvocatoriesTable.id,
                ConvocatoriesTable.locationLat,
                ConvocatoriesTable.locationLng,
                ConvocatoriesTable.scheduledAt,
                ConvocatoriesTable.addressText,
            )

    private fun membersQuery() =
        LeagueMembersTable.join(LeaguesTable, JoinType.INNER, LeagueMembersTable.leagueId, LeaguesTable.id)
            .selectAll()

    private fun ResultRow.toPointMatch() = PointMatch(
        lat = this[ConvocatoriesTable.locationLat],
        lng = this[ConvocatoriesTable.locationLng],
        at = this[ConvocatoriesTable.scheduledAt],
        addressText = this[ConvocatoriesTable.addressText],
    )

    private fun ResultRow.toLeague() = LeagueRecord(
        id = this[LeaguesTable.id].value,
        weekStart = this[LeaguesTable.weekStart],
        zoneKey = this[LeaguesTable.zoneKey],
        zoneName = this[LeaguesTable.zoneName],
        division = division(this[LeaguesTable.division]),
        groupNumber = this[LeaguesTable.groupNumber],
        createdAt = this[LeaguesTable.createdAt],
        closedAt = this[LeaguesTable.closedAt],
    )

    private fun ResultRow.toMember() = LeagueMemberRecord(
        id = this[LeagueMembersTable.id].value,
        league = toLeague(),
        playerId = this[LeagueMembersTable.playerId].value,
        weekStart = this[LeagueMembersTable.weekStart],
        joinedAt = this[LeagueMembersTable.joinedAt],
        finalRank = this[LeagueMembersTable.finalRank],
        finalPoints = this[LeagueMembersTable.finalPoints],
        outcome = this[LeagueMembersTable.outcome]?.let(LeagueOutcome::fromKey),
        divisionAfter = this[LeagueMembersTable.divisionAfter]?.let(::division),
        notifiedAt = this[LeagueMembersTable.notifiedAt],
        seenAt = this[LeagueMembersTable.seenAt],
    )

    /** Solo este repositorio escribe divisiones: una clave desconocida es un dato corrupto. */
    private fun division(key: String): LeagueDivision =
        checkNotNull(LeagueDivision.fromKey(key)) { "División de liga desconocida: $key" }

    companion object {
        /** Reintentos de [assign] cuando otro crea a la vez el grupo que iba a crear. */
        private const val ASSIGN_ATTEMPTS = 3

        private val BASE_KEYS = PointReason.BASE.map { it.key }
        private val PUSH_OUTCOMES = listOf(LeagueOutcome.PROMOTED.key, LeagueOutcome.DEMOTED.key)
    }
}
