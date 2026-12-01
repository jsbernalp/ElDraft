package com.eldraft.backend.repository

import com.eldraft.backend.db.tables.AttendanceRecordsTable
import com.eldraft.backend.db.tables.ConvocatoriesTable
import com.eldraft.backend.db.tables.GamificationMetaTable
import com.eldraft.backend.db.tables.RatingsTable
import com.eldraft.backend.db.tables.TrustPointsTable
import com.eldraft.backend.service.Attendee
import com.eldraft.backend.service.MatchFacts
import com.eldraft.backend.service.PointReason
import org.jetbrains.exposed.sql.JoinType
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.countDistinct
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.min
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.sum
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Lo que la liquidación necesita de una convocatoria. */
data class PointsMatchRecord(
    val id: UUID,
    val organizerId: UUID,
    val status: String,
    val scheduledAt: LocalDateTime,
    val pointsSettledAt: LocalDateTime?,
    val sportsmanshipSettledAt: LocalDateTime?,
) {
    fun facts() = MatchFacts(organizerId = organizerId, status = status, scheduledAt = scheduledAt)
}

/**
 * Una fila de `trust_points` lista para insertar. [score] solo va en las de
 * compañerismo: el promedio de Deportividad recibido (capa 3b).
 */
data class PointRow(
    val playerId: UUID,
    val reason: PointReason,
    val points: Int,
    val matchDate: LocalDate,
    val weekStart: LocalDate,
    val awardedAt: LocalDateTime,
    val score: Double? = null,
)

/** Una línea de puntos ya otorgada; [format] es el del partido (null si no se encontró). */
data class PointLineRecord(
    val convocatoryId: UUID,
    val reason: String,
    val points: Int,
    val matchDate: LocalDate,
    val awardedAt: LocalDateTime,
    val format: String?,
)

/** Una nota de Deportividad y quién la dio. */
data class RaterScore(val raterId: UUID, val score: Int)

/**
 * Calificaciones de Deportividad recibidas en un partido: [count] es cuántos
 * calificadores DISTINTOS hubo y [average], el promedio de una nota por cada uno.
 */
data class RatingsReceived(val average: Double, val count: Int) {
    companion object {
        /**
         * Reduce las notas a una por calificador, la primera en llegar ([scores]
         * va en orden de llegada). `ratings` no tiene índice único y el envío no
         * es atómico, así que un doble envío deja dos filas del mismo calificador:
         * sin esto, una sola persona cumpliría el mínimo de calificaciones.
         */
        fun firstPerRater(scores: List<RaterScore>): RatingsReceived {
            val perRater = scores.distinctBy { it.raterId }.map { it.score }
            return RatingsReceived(
                average = if (perRater.isEmpty()) 0.0 else perRater.average(),
                count = perRater.size,
            )
        }
    }
}

/** Puntos acumulados: en total y en la semana pedida (por fecha de otorgamiento). */
data class PointTotals(val total: Int, val week: Int)

/** Un escaneo validado cuyo partido todavía no se liquida. */
data class PendingScan(
    val convocatoryId: UUID,
    val organizerId: UUID,
    val scheduledAt: LocalDateTime,
    val scannedAt: LocalDateTime,
)

/**
 * Acceso a datos de los puntos de confianza (capa 3a). Clase y métodos `open`
 * para que los tests de servicio la sustituyan sin base de datos.
 */
open class TrustPointsRepository {

    /** Momento del lanzamiento: nada anterior da puntos ni racha. Null si no se escribió. */
    open fun pointsSince(): LocalDateTime? = transaction {
        GamificationMetaTable.selectAll()
            .where { GamificationMetaTable.key eq POINTS_SINCE_KEY }
            .singleOrNull()
            ?.get(GamificationMetaTable.value)
            ?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
    }

    open fun findMatch(convocatoryId: UUID): PointsMatchRecord? = transaction {
        ConvocatoriesTable.selectAll()
            .where { ConvocatoriesTable.id eq convocatoryId }
            .singleOrNull()
            ?.toMatch()
    }

    /**
     * Partidos con la ventana del QR cerrada y su margen de gracia vencido
     * ([cutoff] = ahora − 45 min − 1 min) y sin
     * liquidar, desde el lanzamiento. Orden scheduled_at, id: el tope diario se
     * lo llevan los primeros, también al ponerse al día tras una caída.
     */
    open fun dueForSettlement(cutoff: LocalDateTime, since: LocalDateTime): List<PointsMatchRecord> = transaction {
        ConvocatoriesTable.selectAll()
            .where {
                ConvocatoriesTable.pointsSettledAt.isNull() and
                    (ConvocatoriesTable.scheduledAt lessEq cutoff) and
                    (ConvocatoriesTable.scheduledAt greaterEq since)
            }
            .orderBy(ConvocatoriesTable.scheduledAt to SortOrder.ASC, ConvocatoriesTable.id to SortOrder.ASC)
            .map { it.toMatch() }
    }

    /** Asistentes validados del partido: uno por jugador, con su primer escaneo. */
    open fun validatedAttendees(convocatoryId: UUID): List<Attendee> = transaction {
        val first = AttendanceRecordsTable.scannedAt.min()
        AttendanceRecordsTable.select(AttendanceRecordsTable.playerId, first)
            .where {
                (AttendanceRecordsTable.convocatoryId eq convocatoryId) and
                    (AttendanceRecordsTable.validated eq true) and
                    AttendanceRecordsTable.scannedAt.isNotNull()
            }
            .groupBy(AttendanceRecordsTable.playerId)
            .mapNotNull { row ->
                row[first]?.let { Attendee(row[AttendanceRecordsTable.playerId].value, it) }
            }
    }

    /** Partidos de [date] (fecha local del partido) que ya le dieron puntos base al jugador. */
    open fun matchesWithBasePoints(playerId: UUID, date: LocalDate): Int = transaction {
        val matches = TrustPointsTable.convocatoryId.countDistinct()
        TrustPointsTable.select(matches)
            .where {
                (TrustPointsTable.playerId eq playerId) and
                    (TrustPointsTable.matchDate eq date) and
                    (TrustPointsTable.reason inList BASE_KEYS)
            }
            .single()[matches]
            .toInt()
    }

    /**
     * Liquida los puntos base del partido en UNA transacción: bloquea la fila de
     * la convocatoria, recomprueba que siga sin liquidar, inserta (insertIgnore
     * sobre el índice único jugador+partido+motivo) y marca `points_settled_at`.
     * False si otro ya la había liquidado.
     */
    open fun settleMatch(convocatoryId: UUID, awards: List<PointRow>, now: LocalDateTime): Boolean = transaction {
        val row = ConvocatoriesTable.select(ConvocatoriesTable.pointsSettledAt)
            .where { ConvocatoriesTable.id eq convocatoryId }
            .forUpdate()
            .singleOrNull() ?: return@transaction false
        if (row[ConvocatoriesTable.pointsSettledAt] != null) return@transaction false
        insertAll(convocatoryId, awards)
        ConvocatoriesTable.update({ ConvocatoriesTable.id eq convocatoryId }) {
            it[pointsSettledAt] = now
        }
        true
    }

    /** Partidos ya liquidados, con 24 h desde el inicio ([cutoff] = ahora − 24 h) y sin compañerismo. */
    open fun dueForSportsmanship(cutoff: LocalDateTime, since: LocalDateTime): List<PointsMatchRecord> = transaction {
        ConvocatoriesTable.selectAll()
            .where {
                ConvocatoriesTable.pointsSettledAt.isNotNull() and
                    ConvocatoriesTable.sportsmanshipSettledAt.isNull() and
                    (ConvocatoriesTable.scheduledAt lessEq cutoff) and
                    (ConvocatoriesTable.scheduledAt greaterEq since)
            }
            .orderBy(ConvocatoriesTable.scheduledAt to SortOrder.ASC, ConvocatoriesTable.id to SortOrder.ASC)
            .map { it.toMatch() }
    }

    /**
     * Notas de Deportividad que [playerId] recibió en el partido, una por
     * calificador (ver [RatingsReceived.firstPerRater]).
     */
    open fun sportsmanshipReceived(convocatoryId: UUID, playerId: UUID): RatingsReceived = transaction {
        val scores = RatingsTable.select(RatingsTable.raterId, RatingsTable.sportsmanshipScore)
            .where {
                (RatingsTable.convocatoryId eq convocatoryId) and
                    (RatingsTable.ratedPlayerId eq playerId)
            }
            .orderBy(RatingsTable.createdAt to SortOrder.ASC, RatingsTable.id to SortOrder.ASC)
            .map { RaterScore(it[RatingsTable.raterId].value, it[RatingsTable.sportsmanshipScore]) }
        RatingsReceived.firstPerRater(scores)
    }

    /** Jugadores que ya tienen puntos base en el partido (los únicos que pueden sumar compañerismo). */
    open fun playersWithBasePoints(convocatoryId: UUID): List<UUID> = transaction {
        TrustPointsTable.select(TrustPointsTable.playerId)
            .where {
                (TrustPointsTable.convocatoryId eq convocatoryId) and
                    (TrustPointsTable.reason inList BASE_KEYS)
            }
            .withDistinct()
            .map { it[TrustPointsTable.playerId].value }
    }

    /** Mismo patrón que [settleMatch], sobre `sportsmanship_settled_at`. */
    open fun settleSportsmanship(convocatoryId: UUID, awards: List<PointRow>, now: LocalDateTime): Boolean = transaction {
        val row = ConvocatoriesTable.select(ConvocatoriesTable.sportsmanshipSettledAt)
            .where { ConvocatoriesTable.id eq convocatoryId }
            .forUpdate()
            .singleOrNull() ?: return@transaction false
        if (row[ConvocatoriesTable.sportsmanshipSettledAt] != null) return@transaction false
        insertAll(convocatoryId, awards)
        ConvocatoriesTable.update({ ConvocatoriesTable.id eq convocatoryId }) {
            it[sportsmanshipSettledAt] = now
        }
        true
    }

    /** Las líneas que [playerId] ganó en el partido. */
    open fun pointsForMatch(convocatoryId: UUID, playerId: UUID): List<PointLineRecord> = transaction {
        linesQuery()
            .where {
                (TrustPointsTable.convocatoryId eq convocatoryId) and
                    (TrustPointsTable.playerId eq playerId)
            }
            .orderBy(TrustPointsTable.awardedAt to SortOrder.ASC, TrustPointsTable.reason to SortOrder.ASC)
            .map { it.toLine() }
    }

    /** Total de puntos del jugador y los de la semana que empieza en [weekStart]. */
    open fun totals(playerId: UUID, weekStart: LocalDate): PointTotals = transaction {
        val sum = TrustPointsTable.points.sum()
        val total = TrustPointsTable.select(sum)
            .where { TrustPointsTable.playerId eq playerId }
            .single()[sum] ?: 0
        val week = TrustPointsTable.select(sum)
            .where { (TrustPointsTable.playerId eq playerId) and (TrustPointsTable.weekStart eq weekStart) }
            .single()[sum] ?: 0
        PointTotals(total = total, week = week)
    }

    /** Las últimas [limit] líneas del jugador, la más reciente primero. */
    open fun recentLines(playerId: UUID, limit: Int): List<PointLineRecord> = transaction {
        linesQuery()
            .where { TrustPointsTable.playerId eq playerId }
            .orderBy(TrustPointsTable.awardedAt to SortOrder.DESC, TrustPointsTable.reason to SortOrder.ASC)
            .limit(limit)
            .map { it.toLine() }
    }

    /**
     * Partidos que el jugador escaneó y aún no se liquidan (ni están cancelados),
     * desde el lanzamiento: sus puntos están "en juego".
     */
    open fun pendingScans(playerId: UUID, since: LocalDateTime): List<PendingScan> = transaction {
        val first = AttendanceRecordsTable.scannedAt.min()
        AttendanceRecordsTable
            .join(ConvocatoriesTable, JoinType.INNER, AttendanceRecordsTable.convocatoryId, ConvocatoriesTable.id)
            .select(
                AttendanceRecordsTable.convocatoryId,
                ConvocatoriesTable.organizerId,
                ConvocatoriesTable.scheduledAt,
                first,
            )
            .where {
                (AttendanceRecordsTable.playerId eq playerId) and
                    (AttendanceRecordsTable.validated eq true) and
                    AttendanceRecordsTable.scannedAt.isNotNull() and
                    ConvocatoriesTable.pointsSettledAt.isNull() and
                    (ConvocatoriesTable.status neq CANCELLED) and
                    (ConvocatoriesTable.scheduledAt greaterEq since)
            }
            .groupBy(AttendanceRecordsTable.convocatoryId, ConvocatoriesTable.organizerId, ConvocatoriesTable.scheduledAt)
            .mapNotNull { row ->
                val scannedAt = row[first] ?: return@mapNotNull null
                PendingScan(
                    convocatoryId = row[AttendanceRecordsTable.convocatoryId].value,
                    organizerId = row[ConvocatoriesTable.organizerId].value,
                    scheduledAt = row[ConvocatoriesTable.scheduledAt],
                    scannedAt = scannedAt,
                )
            }
    }

    private fun insertAll(convocatoryId: UUID, awards: List<PointRow>) {
        awards.forEach { insertPointIgnore(convocatoryId, it) }
    }

    private fun linesQuery() =
        TrustPointsTable.join(ConvocatoriesTable, JoinType.LEFT, TrustPointsTable.convocatoryId, ConvocatoriesTable.id)
            .select(
                TrustPointsTable.convocatoryId,
                TrustPointsTable.reason,
                TrustPointsTable.points,
                TrustPointsTable.matchDate,
                TrustPointsTable.awardedAt,
                ConvocatoriesTable.format,
            )

    private fun ResultRow.toLine() = PointLineRecord(
        convocatoryId = this[TrustPointsTable.convocatoryId].value,
        reason = this[TrustPointsTable.reason],
        points = this[TrustPointsTable.points],
        matchDate = this[TrustPointsTable.matchDate],
        awardedAt = this[TrustPointsTable.awardedAt],
        format = this.getOrNull(ConvocatoriesTable.format),
    )

    private fun ResultRow.toMatch() = PointsMatchRecord(
        id = this[ConvocatoriesTable.id].value,
        organizerId = this[ConvocatoriesTable.organizerId].value,
        status = this[ConvocatoriesTable.status],
        scheduledAt = this[ConvocatoriesTable.scheduledAt],
        pointsSettledAt = this[ConvocatoriesTable.pointsSettledAt],
        sportsmanshipSettledAt = this[ConvocatoriesTable.sportsmanshipSettledAt],
    )

    companion object {
        /** Clave de `gamification_meta` con el momento del lanzamiento. */
        const val POINTS_SINCE_KEY = "points_since"

        private const val CANCELLED = "cancelled"
        private val BASE_KEYS = PointReason.BASE.map { it.key }

        /** Cómo se guarda `points_since`: hora local sin zona, con segundos. */
        fun formatSince(now: LocalDateTime): String =
            now.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
    }
}

/**
 * Inserta una fila de `trust_points` con insertIgnore sobre el índice único
 * jugador+partido+motivo, dentro de la transacción de quien llama. Devuelve
 * cuántas insertó (0 si ya existía). La comparten la liquidación y los retos.
 */
internal fun insertPointIgnore(convocatoryId: UUID, a: PointRow): Int =
    TrustPointsTable.insertIgnore {
        it[playerId] = a.playerId
        it[TrustPointsTable.convocatoryId] = convocatoryId
        it[reason] = a.reason.key
        it[points] = a.points
        it[matchDate] = a.matchDate
        it[weekStart] = a.weekStart
        it[awardedAt] = a.awardedAt
        it[score] = a.score
    }.insertedCount
