package com.eldraft.backend.repository

import com.eldraft.backend.db.tables.WeeklyQuestsTable
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/** Un reto guardado; [slot] y [questKey] tal cual están en la base. */
data class QuestRecord(
    val id: UUID,
    val weekStart: LocalDate,
    val slot: String,
    val questKey: String,
    val goal: Int,
    val points: Int,
    val completedAt: LocalDateTime?,
    val completedConvocatoryId: UUID?,
)

/** Un reto por guardar: nivel, clave, meta y puntos del catálogo al asignarlo. */
data class QuestAssignment(val slot: String, val questKey: String, val goal: Int, val points: Int)

/**
 * Acceso a datos de los retos de la semana (capa 3b). Clase y métodos `open`
 * para los tests de servicio.
 */
open class QuestRepository {

    /** Los retos guardados del jugador en la semana [weekStart]. */
    open fun assigned(playerId: UUID, weekStart: LocalDate): List<QuestRecord> = transaction {
        WeeklyQuestsTable.selectAll()
            .where { (WeeklyQuestsTable.playerId eq playerId) and (WeeklyQuestsTable.weekStart eq weekStart) }
            .map {
                QuestRecord(
                    id = it[WeeklyQuestsTable.id].value,
                    weekStart = it[WeeklyQuestsTable.weekStart],
                    slot = it[WeeklyQuestsTable.slot],
                    questKey = it[WeeklyQuestsTable.questKey],
                    goal = it[WeeklyQuestsTable.goal],
                    points = it[WeeklyQuestsTable.points],
                    completedAt = it[WeeklyQuestsTable.completedAt],
                    completedConvocatoryId = it[WeeklyQuestsTable.completedConvocatoryId],
                )
            }
    }

    /**
     * Guarda la asignación de la semana con insertIgnore sobre
     * jugador+semana+nivel, en UNA transacción: si ya estaba guardada, manda la
     * que hay.
     */
    open fun ensureAssigned(playerId: UUID, weekStart: LocalDate, quests: List<QuestAssignment>, now: LocalDateTime) {
        transaction {
            quests.forEach { q ->
                WeeklyQuestsTable.insertIgnore {
                    it[WeeklyQuestsTable.playerId] = playerId
                    it[WeeklyQuestsTable.weekStart] = weekStart
                    it[slot] = q.slot
                    it[questKey] = q.questKey
                    it[goal] = q.goal
                    it[points] = q.points
                    it[assignedAt] = now
                }
            }
        }
    }

    /**
     * Completa el reto y otorga sus puntos en UNA transacción: marca
     * `completed_at` solo si seguía sin completar y, solo si la marcó, inserta
     * [row] en `trust_points` (insertIgnore, con el partido que lo completó).
     * False si ya estaba completo.
     */
    open fun complete(questId: UUID, convocatoryId: UUID, row: PointRow, now: LocalDateTime): Boolean = transaction {
        val updated = WeeklyQuestsTable.update({
            (WeeklyQuestsTable.id eq questId) and WeeklyQuestsTable.completedAt.isNull()
        }) {
            it[completedAt] = now
            it[completedConvocatoryId] = convocatoryId
        }
        if (updated == 0) return@transaction false
        insertPointIgnore(convocatoryId, row)
        true
    }
}
