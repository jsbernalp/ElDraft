package com.eldraft.backend.repository

import com.eldraft.backend.db.tables.AttendanceRecordsTable
import com.eldraft.backend.db.tables.ConvocatoriesTable
import com.eldraft.backend.db.tables.PlayerBadgesTable
import com.eldraft.backend.db.tables.PostulationsTable
import com.eldraft.backend.db.tables.TrustPointsTable
import com.eldraft.backend.service.BadgeKey
import com.eldraft.backend.service.EvaluationStage
import com.eldraft.backend.service.PointReason
import com.eldraft.backend.service.VerifiedMatch
import org.jetbrains.exposed.sql.JoinType
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.alias
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.min
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.time.LocalDateTime
import java.util.UUID

/** Lo que la evaluación de insignias necesita de una convocatoria. */
data class BadgeMatchRecord(
    val id: UUID,
    val organizerId: UUID,
    val status: String,
    val scheduledAt: LocalDateTime,
    val pointsSettledAt: LocalDateTime?,
    val sportsmanshipSettledAt: LocalDateTime?,
    val badgesSettledAt: LocalDateTime?,
    val sportsmanshipBadgesSettledAt: LocalDateTime?,
)

/** Una insignia ganada; [key] tal cual está guardada (puede no estar en el catálogo). */
data class EarnedBadgeRecord(
    val key: String,
    val convocatoryId: UUID?,
    val earnedAt: LocalDateTime,
    val seenAt: LocalDateTime?,
)

/**
 * Acceso a datos de las insignias (capa 3b). Clase y métodos `open` para que los
 * tests de servicio la sustituyan sin base de datos.
 */
open class BadgeRepository {

    open fun findMatch(convocatoryId: UUID): BadgeMatchRecord? = transaction {
        ConvocatoriesTable.selectAll()
            .where { ConvocatoriesTable.id eq convocatoryId }
            .singleOrNull()
            ?.toMatch()
    }

    /**
     * Partidos con los puntos base ya liquidados y sin evaluar insignias, desde
     * el lanzamiento. Orden scheduled_at, id: el mismo de la liquidación, para
     * que cada insignia quede con el partido en que se alcanzó la meta.
     */
    open fun dueForBadges(since: LocalDateTime): List<BadgeMatchRecord> = transaction {
        ConvocatoriesTable.selectAll()
            .where {
                ConvocatoriesTable.pointsSettledAt.isNotNull() and
                    ConvocatoriesTable.badgesSettledAt.isNull() and
                    (ConvocatoriesTable.scheduledAt greaterEq since)
            }
            .orderBy(ConvocatoriesTable.scheduledAt to SortOrder.ASC, ConvocatoriesTable.id to SortOrder.ASC)
            .map { it.toMatch() }
    }

    /**
     * Partidos con el compañerismo ya repartido, las insignias base ya evaluadas
     * y sin evaluar las de compañerismo. Mismo orden.
     */
    open fun dueForSportsmanshipBadges(since: LocalDateTime): List<BadgeMatchRecord> = transaction {
        ConvocatoriesTable.selectAll()
            .where {
                ConvocatoriesTable.sportsmanshipSettledAt.isNotNull() and
                    ConvocatoriesTable.badgesSettledAt.isNotNull() and
                    ConvocatoriesTable.sportsmanshipBadgesSettledAt.isNull() and
                    (ConvocatoriesTable.scheduledAt greaterEq since)
            }
            .orderBy(ConvocatoriesTable.scheduledAt to SortOrder.ASC, ConvocatoriesTable.id to SortOrder.ASC)
            .map { it.toMatch() }
    }

    /**
     * Los partidos verificados del jugador desde [since], en una consulta: sus
     * filas base de `trust_points` (attendance, early_arrival u organized) con la
     * convocatoria, su primer escaneo validado, su postulación aprobada y la nota
     * de Deportividad guardada en su fila `sportsmanship`. Orden cronológico.
     */
    open fun verifiedMatches(playerId: UUID, since: LocalDateTime): List<VerifiedMatch> = transaction {
        val sportsmanship = TrustPointsTable.alias("sp")
        val score = sportsmanship[TrustPointsTable.score]
        val firstScan = AttendanceRecordsTable.scannedAt.min()
        TrustPointsTable
            .join(ConvocatoriesTable, JoinType.INNER, TrustPointsTable.convocatoryId, ConvocatoriesTable.id)
            .join(AttendanceRecordsTable, JoinType.INNER, additionalConstraint = {
                (AttendanceRecordsTable.convocatoryId eq TrustPointsTable.convocatoryId) and
                    (AttendanceRecordsTable.playerId eq TrustPointsTable.playerId) and
                    (AttendanceRecordsTable.validated eq true) and
                    AttendanceRecordsTable.scannedAt.isNotNull()
            })
            .join(PostulationsTable, JoinType.LEFT, additionalConstraint = {
                (PostulationsTable.convocatoryId eq TrustPointsTable.convocatoryId) and
                    (PostulationsTable.playerId eq TrustPointsTable.playerId) and
                    (PostulationsTable.status eq APPROVED)
            })
            .join(sportsmanship, JoinType.LEFT, additionalConstraint = {
                (sportsmanship[TrustPointsTable.convocatoryId] eq TrustPointsTable.convocatoryId) and
                    (sportsmanship[TrustPointsTable.playerId] eq TrustPointsTable.playerId) and
                    (sportsmanship[TrustPointsTable.reason] eq PointReason.SPORTSMANSHIP.key)
            })
            .select(
                ConvocatoriesTable.id,
                ConvocatoriesTable.organizerId,
                ConvocatoriesTable.scheduledAt,
                ConvocatoriesTable.ambiente,
                ConvocatoriesTable.locationLat,
                ConvocatoriesTable.locationLng,
                PostulationsTable.position,
                PostulationsTable.createdAt,
                score,
                firstScan,
            )
            .where {
                (TrustPointsTable.playerId eq playerId) and
                    (TrustPointsTable.reason inList BASE_KEYS) and
                    (ConvocatoriesTable.scheduledAt greaterEq since)
            }
            .groupBy(
                ConvocatoriesTable.id,
                ConvocatoriesTable.organizerId,
                ConvocatoriesTable.scheduledAt,
                ConvocatoriesTable.ambiente,
                ConvocatoriesTable.locationLat,
                ConvocatoriesTable.locationLng,
                PostulationsTable.position,
                PostulationsTable.createdAt,
                score,
            )
            .orderBy(ConvocatoriesTable.scheduledAt to SortOrder.ASC, ConvocatoriesTable.id to SortOrder.ASC)
            .mapNotNull { row ->
                val scannedAt = row[firstScan] ?: return@mapNotNull null
                row.toVerified(playerId, scannedAt, row[score])
            }
            .distinctBy { it.convocatoryId }
    }

    /**
     * El partido de [playerId] tal como quedaría si se verifica: convocatoria,
     * primer escaneo validado y postulación aprobada, sin nota de Deportividad.
     * Null si no escaneó. Para proyectar las insignias "en juego".
     */
    open fun candidateMatch(convocatoryId: UUID, playerId: UUID): VerifiedMatch? = transaction {
        val firstScan = AttendanceRecordsTable.scannedAt.min()
        ConvocatoriesTable
            .join(AttendanceRecordsTable, JoinType.INNER, additionalConstraint = {
                (AttendanceRecordsTable.convocatoryId eq ConvocatoriesTable.id) and
                    (AttendanceRecordsTable.playerId eq playerId) and
                    (AttendanceRecordsTable.validated eq true) and
                    AttendanceRecordsTable.scannedAt.isNotNull()
            })
            .join(PostulationsTable, JoinType.LEFT, additionalConstraint = {
                (PostulationsTable.convocatoryId eq ConvocatoriesTable.id) and
                    (PostulationsTable.playerId eq playerId) and
                    (PostulationsTable.status eq APPROVED)
            })
            .select(
                ConvocatoriesTable.id,
                ConvocatoriesTable.organizerId,
                ConvocatoriesTable.scheduledAt,
                ConvocatoriesTable.ambiente,
                ConvocatoriesTable.locationLat,
                ConvocatoriesTable.locationLng,
                PostulationsTable.position,
                PostulationsTable.createdAt,
                firstScan,
            )
            .where { ConvocatoriesTable.id eq convocatoryId }
            .groupBy(
                ConvocatoriesTable.id,
                ConvocatoriesTable.organizerId,
                ConvocatoriesTable.scheduledAt,
                ConvocatoriesTable.ambiente,
                ConvocatoriesTable.locationLat,
                ConvocatoriesTable.locationLng,
                PostulationsTable.position,
                PostulationsTable.createdAt,
            )
            .firstNotNullOfOrNull { row ->
                row[firstScan]?.let { row.toVerified(playerId, it, null) }
            }
    }

    /** Las insignias ganadas por el jugador, la más antigua primero. */
    open fun earned(playerId: UUID): List<EarnedBadgeRecord> = transaction {
        PlayerBadgesTable.selectAll()
            .where { PlayerBadgesTable.playerId eq playerId }
            .orderBy(PlayerBadgesTable.earnedAt to SortOrder.ASC, PlayerBadgesTable.badgeKey to SortOrder.ASC)
            .map {
                EarnedBadgeRecord(
                    key = it[PlayerBadgesTable.badgeKey],
                    convocatoryId = it[PlayerBadgesTable.convocatoryId],
                    earnedAt = it[PlayerBadgesTable.earnedAt],
                    seenAt = it[PlayerBadgesTable.seenAt],
                )
            }
    }

    /**
     * Otorga [keys] con insertIgnore sobre jugador+insignia, en UNA transacción.
     * Devuelve solo las que insertó esta llamada: las que ya tenía no vuelven a
     * avisarse.
     */
    open fun award(playerId: UUID, keys: Collection<BadgeKey>, convocatoryId: UUID, now: LocalDateTime): Set<BadgeKey> =
        transaction {
            keys.filterTo(linkedSetOf()) { key ->
                PlayerBadgesTable.insertIgnore {
                    it[PlayerBadgesTable.playerId] = playerId
                    it[badgeKey] = key.key
                    it[PlayerBadgesTable.convocatoryId] = convocatoryId
                    it[earnedAt] = now
                }.insertedCount > 0
            }
        }

    /** Marca evaluado el reparto [stage] del partido. False si ya lo estaba. */
    open fun markSettled(convocatoryId: UUID, stage: EvaluationStage, now: LocalDateTime): Boolean = transaction {
        val marker = when (stage) {
            EvaluationStage.BASE -> ConvocatoriesTable.badgesSettledAt
            EvaluationStage.SPORTSMANSHIP -> ConvocatoriesTable.sportsmanshipBadgesSettledAt
        }
        ConvocatoriesTable.update({ (ConvocatoriesTable.id eq convocatoryId) and marker.isNull() }) {
            it[marker] = now
        } > 0
    }

    /** Marca vistas (ya celebradas) las [keys] del jugador que no lo estaban. */
    open fun markSeen(playerId: UUID, keys: Collection<BadgeKey>, now: LocalDateTime): Int = transaction {
        if (keys.isEmpty()) return@transaction 0
        PlayerBadgesTable.update({
            (PlayerBadgesTable.playerId eq playerId) and
                (PlayerBadgesTable.badgeKey inList keys.map { it.key }) and
                PlayerBadgesTable.seenAt.isNull()
        }) {
            it[seenAt] = now
        }
    }

    private fun ResultRow.toVerified(playerId: UUID, firstScanAt: LocalDateTime, score: Double?): VerifiedMatch {
        val isOrganizer = this[ConvocatoriesTable.organizerId].value == playerId
        return VerifiedMatch(
            convocatoryId = this[ConvocatoriesTable.id].value,
            scheduledAt = this[ConvocatoriesTable.scheduledAt],
            firstScanAt = firstScanAt,
            isOrganizer = isOrganizer,
            ambiente = this[ConvocatoriesTable.ambiente],
            lat = this[ConvocatoriesTable.locationLat],
            lng = this[ConvocatoriesTable.locationLng],
            position = if (isOrganizer) null else this.getOrNull(PostulationsTable.position),
            postulatedAt = if (isOrganizer) null else this.getOrNull(PostulationsTable.createdAt),
            sportsmanshipScore = score,
        )
    }

    private fun ResultRow.toMatch() = BadgeMatchRecord(
        id = this[ConvocatoriesTable.id].value,
        organizerId = this[ConvocatoriesTable.organizerId].value,
        status = this[ConvocatoriesTable.status],
        scheduledAt = this[ConvocatoriesTable.scheduledAt],
        pointsSettledAt = this[ConvocatoriesTable.pointsSettledAt],
        sportsmanshipSettledAt = this[ConvocatoriesTable.sportsmanshipSettledAt],
        badgesSettledAt = this[ConvocatoriesTable.badgesSettledAt],
        sportsmanshipBadgesSettledAt = this[ConvocatoriesTable.sportsmanshipBadgesSettledAt],
    )

    private companion object {
        const val APPROVED = "approved"
        val BASE_KEYS = PointReason.BASE.map { it.key }
    }
}
