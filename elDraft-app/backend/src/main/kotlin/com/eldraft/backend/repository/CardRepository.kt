package com.eldraft.backend.repository

import com.eldraft.backend.db.tables.ConvocatoriesTable
import com.eldraft.backend.db.tables.PlayerCardsTable
import com.eldraft.backend.service.CardReason
import org.jetbrains.exposed.sql.JoinType
import org.jetbrains.exposed.sql.Op
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.time.LocalDateTime
import java.util.UUID

/**
 * Una fila de `player_cards`. [matchFormat] y [matchScheduledAt] son el formato
 * y la hora del partido de origen; solo los traen [CardRepository.active] y
 * [CardRepository.activeFor], y quedan null si la convocatoria ya no existe
 * (`convocatory_id` no tiene FK).
 */
data class CardRecord(
    val id: UUID,
    val playerId: UUID,
    val reason: CardReason,
    val convocatoryId: UUID,
    val issuedAt: LocalDateTime,
    val countsFrom: LocalDateTime,
    val revokedAt: LocalDateTime? = null,
    val seenAt: LocalDateTime? = null,
    val matchFormat: String? = null,
    val matchScheduledAt: LocalDateTime? = null,
)

/**
 * Acceso a datos de las tarjetas (capa 3c). Clase y métodos `open` para que los
 * tests de servicio la sustituyan sin base de datos. Una fila con un `reason`
 * fuera del catálogo se ignora al leer.
 */
open class CardRepository {

    /**
     * Emite la tarjeta con insertIgnore sobre jugador+partido+motivo. True si la
     * insertó esta llamada; false si ese origen ya tenía tarjeta (revocada o no).
     */
    open fun insertIgnore(
        playerId: UUID,
        convocatoryId: UUID,
        reason: CardReason,
        issuedAt: LocalDateTime,
        countsFrom: LocalDateTime,
    ): Boolean = transaction {
        PlayerCardsTable.insertIgnore {
            it[PlayerCardsTable.playerId] = playerId
            it[PlayerCardsTable.convocatoryId] = convocatoryId
            it[PlayerCardsTable.reason] = reason.key
            it[PlayerCardsTable.issuedAt] = issuedAt
            it[PlayerCardsTable.countsFrom] = countsFrom
        }.insertedCount > 0
    }

    /** Las tarjetas de [reason] emitidas por el partido [convocatoryId], revocadas incluidas, de todos los jugadores. */
    open fun byOrigin(convocatoryId: UUID, reason: CardReason): List<CardRecord> = transaction {
        PlayerCardsTable.selectAll()
            .where { (PlayerCardsTable.convocatoryId eq convocatoryId) and (PlayerCardsTable.reason eq reason.key) }
            .orderBy(PlayerCardsTable.issuedAt to SortOrder.ASC)
            .mapNotNull { it.toCard(withMatch = false) }
    }

    /** Pone `revoked_at` = [at] en [ids]; [at] null restaura la misma fila (conserva `seen_at`). */
    open fun setRevoked(ids: Collection<UUID>, at: LocalDateTime?): Int {
        if (ids.isEmpty()) return 0
        return transaction {
            PlayerCardsTable.update({ PlayerCardsTable.id inList ids }) {
                it[revokedAt] = at
            }
        }
    }

    /** Las tarjetas no revocadas de [playerId] (limpias incluidas), con formato y hora del partido. */
    open fun active(playerId: UUID): List<CardRecord> =
        notRevoked { PlayerCardsTable.playerId eq playerId }

    /** Lo mismo que [active] para varios jugadores, en una sola consulta. */
    open fun activeFor(playerIds: Collection<UUID>): List<CardRecord> {
        if (playerIds.isEmpty()) return emptyList()
        return notRevoked { PlayerCardsTable.playerId inList playerIds }
    }

    /** Marca vistas las [ids] de [playerId] que no lo estaban; las de otro jugador no se tocan. */
    open fun markSeen(playerId: UUID, ids: Collection<UUID>, now: LocalDateTime): Int {
        if (ids.isEmpty()) return 0
        return transaction {
            PlayerCardsTable.update({
                (PlayerCardsTable.playerId eq playerId) and
                    (PlayerCardsTable.id inList ids) and
                    PlayerCardsTable.seenAt.isNull()
            }) {
                it[seenAt] = now
            }
        }
    }

    private fun notRevoked(filter: SqlExpressionBuilder.() -> Op<Boolean>): List<CardRecord> = transaction {
        PlayerCardsTable
            .join(ConvocatoriesTable, JoinType.LEFT, PlayerCardsTable.convocatoryId, ConvocatoriesTable.id)
            .selectAll()
            .where { filter() and PlayerCardsTable.revokedAt.isNull() }
            .orderBy(
                PlayerCardsTable.countsFrom to SortOrder.ASC,
                PlayerCardsTable.issuedAt to SortOrder.ASC,
            )
            .mapNotNull { it.toCard(withMatch = true) }
    }

    private fun ResultRow.toCard(withMatch: Boolean): CardRecord? {
        val reason = CardReason.fromKey(this[PlayerCardsTable.reason]) ?: return null
        return CardRecord(
            id = this[PlayerCardsTable.id].value,
            playerId = this[PlayerCardsTable.playerId].value,
            reason = reason,
            convocatoryId = this[PlayerCardsTable.convocatoryId],
            issuedAt = this[PlayerCardsTable.issuedAt],
            countsFrom = this[PlayerCardsTable.countsFrom],
            revokedAt = this[PlayerCardsTable.revokedAt],
            seenAt = this[PlayerCardsTable.seenAt],
            matchFormat = if (withMatch) getOrNull(ConvocatoriesTable.format) else null,
            matchScheduledAt = if (withMatch) getOrNull(ConvocatoriesTable.scheduledAt) else null,
        )
    }
}
