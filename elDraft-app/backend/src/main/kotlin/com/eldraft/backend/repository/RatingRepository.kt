package com.eldraft.backend.repository

import com.eldraft.backend.db.tables.AttendanceRecordsTable
import com.eldraft.backend.db.tables.ConvocatoriesTable
import com.eldraft.backend.db.tables.PlayerNoShowMarksTable
import com.eldraft.backend.db.tables.PlayerProfilesTable
import com.eldraft.backend.db.tables.PostulationsTable
import com.eldraft.backend.db.tables.RatingsTable
import com.eldraft.backend.db.tables.UsersTable
import org.jetbrains.exposed.sql.JoinType
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.or
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.time.LocalDateTime
import java.util.UUID

/** Compañero calificable (escaneó, es el organizador o quedó presente en la declaración). */
data class TeammateRecord(
    val userId: UUID,
    val name: String,
    val avatarUrl: String?,
    val positionPrimary: String?,
    val alreadyRated: Boolean,
)

/**
 * Lo que dice la declaración de asistencia del organizador de una convocatoria.
 * Separado de la consulta para que la regla se pruebe sin base de datos.
 */
data class DeclarationFacts(
    val organizerId: UUID,
    val organizerConfirmed: Boolean,
    val organizerNoShow: Boolean,
    val approvedIds: Set<UUID>,
    val markedAbsentIds: Set<UUID>,
) {
    /**
     * Presentes según la declaración: el organizador y los aprobados que no
     * quedaron marcados ausentes. Vacío si el organizador no declaró o si el
     * consenso lo marcó a él ausente (no estuvo, no puede dar fe).
     */
    val presentIds: Set<UUID>
        get() = if (!organizerConfirmed || organizerNoShow) {
            emptySet()
        } else {
            (approvedIds - markedAbsentIds) + organizerId
        }
}

open class RatingRepository {

    /**
     * True si el usuario registró asistencia validada (escaneó el QR). Es la
     * asistencia FIRME: la usan "Ya llegué", el retiro y el no-show. Para
     * decidir quién puede calificar se usa [canRate], que además acepta la
     * declaración del organizador.
     */
    open fun attended(convocatoryId: UUID, userId: UUID): Boolean = transaction {
        AttendanceRecordsTable.selectAll()
            .where {
                (AttendanceRecordsTable.convocatoryId eq convocatoryId) and
                    (AttendanceRecordsTable.playerId eq userId) and
                    (AttendanceRecordsTable.validated eq true)
            }
            .limit(1)
            .any()
    }

    /** True si alguien escaneó el QR de la convocatoria (asistencia validada). */
    open fun hasAnyScan(convocatoryId: UUID): Boolean = transaction {
        AttendanceRecordsTable.selectAll()
            .where {
                (AttendanceRecordsTable.convocatoryId eq convocatoryId) and
                    (AttendanceRecordsTable.validated eq true)
            }
            .limit(1)
            .any()
    }

    /**
     * True si [userId] PUEDE CALIFICAR en la convocatoria. "La declaración manda":
     * escaneó el QR, o el organizador declaró la asistencia (y el consenso no lo
     * marcó ausente) y [userId] es el organizador o un aprobado que no quedó
     * marcado ausente.
     */
    open fun canRate(convocatoryId: UUID, userId: UUID): Boolean =
        attended(convocatoryId, userId) || userId in declaredPresentIds(convocatoryId)

    /**
     * True si [userId] PUEDE SER CALIFICADO en la convocatoria: escaneó, es el
     * organizador o quedó presente en la declaración. El organizador siempre es
     * calificable, haya llegado o no (p. ej. para valorar su responsabilidad si
     * no se presentó).
     */
    open fun isRateable(convocatoryId: UUID, userId: UUID): Boolean =
        isOrganizer(convocatoryId, userId) ||
            attended(convocatoryId, userId) ||
            userId in declaredPresentIds(convocatoryId)

    /** True si [userId] es el organizador de la convocatoria. */
    open fun isOrganizer(convocatoryId: UUID, userId: UUID): Boolean = transaction {
        ConvocatoriesTable.selectAll()
            .where {
                (ConvocatoriesTable.id eq convocatoryId) and
                    (ConvocatoriesTable.organizerId eq userId)
            }
            .limit(1)
            .any()
    }

    /**
     * Participantes calificables de la convocatoria distintos de [requesterId]:
     * los asistentes con QR validado, el organizador y los presentes declarados.
     * Incluye su ficha y si el solicitante ya los calificó en este partido.
     */
    open fun teammates(convocatoryId: UUID, requesterId: UUID): List<TeammateRecord> = transaction {
        val alreadyRatedIds = RatingsTable.selectAll()
            .where {
                (RatingsTable.convocatoryId eq convocatoryId) and
                    (RatingsTable.raterId eq requesterId)
            }
            .map { it[RatingsTable.ratedPlayerId].value }
            .toSet()

        // Ids calificables = asistentes validados ∪ {organizador} ∪ presentes
        // declarados, menos el solicitante.
        val attendeeIds = AttendanceRecordsTable.selectAll()
            .where {
                (AttendanceRecordsTable.convocatoryId eq convocatoryId) and
                    (AttendanceRecordsTable.validated eq true)
            }
            .map { it[AttendanceRecordsTable.playerId].value }
            .toMutableSet()

        ConvocatoriesTable.selectAll()
            .where { ConvocatoriesTable.id eq convocatoryId }
            .firstOrNull()
            ?.let { attendeeIds.add(it[ConvocatoriesTable.organizerId].value) }
        attendeeIds.addAll(declaredPresentIds(convocatoryId))

        val rateableIds = attendeeIds - requesterId
        if (rateableIds.isEmpty()) return@transaction emptyList()

        (UsersTable.join(
            PlayerProfilesTable,
            JoinType.LEFT,
            onColumn = UsersTable.id,
            otherColumn = PlayerProfilesTable.userId,
        ))
            .selectAll()
            .where { UsersTable.id inList rateableIds }
            .map { it.toTeammate(alreadyRatedIds) }
    }

    /** True si ya existe una calificación de rater→rated en esa convocatoria. */
    open fun hasRated(convocatoryId: UUID, raterId: UUID, ratedPlayerId: UUID): Boolean = transaction {
        RatingsTable.selectAll()
            .where {
                (RatingsTable.convocatoryId eq convocatoryId) and
                    (RatingsTable.raterId eq raterId) and
                    (RatingsTable.ratedPlayerId eq ratedPlayerId)
            }
            .limit(1)
            .any()
    }

    open fun saveRating(
        convocatoryId: UUID,
        raterId: UUID,
        ratedPlayerId: UUID,
        skill: Int,
        sportsmanship: Int,
        responsibility: Int,
    ) = transaction {
        RatingsTable.insert {
            it[RatingsTable.convocatoryId] = convocatoryId
            it[RatingsTable.raterId] = raterId
            it[RatingsTable.ratedPlayerId] = ratedPlayerId
            it[skillScore] = skill
            it[sportsmanshipScore] = sportsmanship
            it[responsibilityScore] = responsibility
            it[createdAt] = LocalDateTime.now()
        }
        Unit
    }

    /**
     * Recalcula los 3 atributos del jugador (habilidad, deportividad,
     * responsabilidad) = promedio de todas las calificaciones recibidas.
     * Si no tiene calificaciones, no hace nada.
     */
    open fun recomputeScores(ratedPlayerId: UUID) = transaction {
        val rows = RatingsTable.selectAll()
            .where { RatingsTable.ratedPlayerId eq ratedPlayerId }
            .toList()
        if (rows.isEmpty()) return@transaction

        val n = rows.size.toDouble()
        val avgSkill = rows.sumOf { it[RatingsTable.skillScore] } / n
        val avgSportsmanship = rows.sumOf { it[RatingsTable.sportsmanshipScore] } / n
        val avgResponsibility = rows.sumOf { it[RatingsTable.responsibilityScore] } / n

        PlayerProfilesTable.update({ PlayerProfilesTable.userId eq ratedPlayerId }) {
            it[skillScore] = avgSkill
            it[sportsmanshipScore] = avgSportsmanship
            it[responsibilityScore] = avgResponsibility
        }
        Unit
    }

    /** Hechos de la declaración de la convocatoria; null si no existe. */
    open fun declarationFacts(convocatoryId: UUID): DeclarationFacts? = transaction {
        val conv = ConvocatoriesTable.selectAll()
            .where { ConvocatoriesTable.id eq convocatoryId }
            .firstOrNull() ?: return@transaction null
        val markedIds = PlayerNoShowMarksTable.selectAll()
            .where { PlayerNoShowMarksTable.convocatoryId eq convocatoryId }
            .map { it[PlayerNoShowMarksTable.playerId].value }
            .toSet()
        val approvedIds = PostulationsTable.selectAll()
            .where {
                (PostulationsTable.convocatoryId eq convocatoryId) and
                    (PostulationsTable.status eq "approved")
            }
            .map { it[PostulationsTable.playerId].value }
            .toSet()
        DeclarationFacts(
            organizerId = conv[ConvocatoriesTable.organizerId].value,
            organizerConfirmed = conv[ConvocatoriesTable.organizerConfirmed],
            organizerNoShow = conv[ConvocatoriesTable.organizerNoShow],
            approvedIds = approvedIds,
            markedAbsentIds = markedIds,
        )
    }

    private fun declaredPresentIds(convocatoryId: UUID): Set<UUID> =
        declarationFacts(convocatoryId)?.presentIds ?: emptySet()

    private fun ResultRow.toTeammate(alreadyRatedIds: Set<UUID>): TeammateRecord {
        val userId = this[UsersTable.id].value
        val hasProfile = this.getOrNull(PlayerProfilesTable.positionPrimary) != null
        return TeammateRecord(
            userId = userId,
            name = this[UsersTable.name],
            avatarUrl = this[UsersTable.avatarUrl],
            positionPrimary = if (hasProfile) this[PlayerProfilesTable.positionPrimary] else null,
            alreadyRated = userId in alreadyRatedIds,
        )
    }
}
