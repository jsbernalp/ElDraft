package com.eldraft.backend.service

import com.eldraft.backend.repository.CardRecord
import java.util.UUID

/** Color de una tarjeta (capa 3c); [key] viaja al cliente. */
enum class CardColor(val key: String) {
    YELLOW("yellow"),
    RED("red"),
}

/**
 * Por qué se emitió una tarjeta; [key] es lo que se guarda en `player_cards.reason`.
 * Amarillas: las dos penalizaciones que ya existían (cancelar tarde como
 * organizador, retirarse tarde estando aprobado). Rojas: no presentarse, sea la
 * ausencia que declara el organizador o el consenso de que el organizador no llegó.
 */
enum class CardReason(val key: String, val color: CardColor) {
    LATE_CANCEL("late_cancel", CardColor.YELLOW),
    LATE_WITHDRAW("late_withdraw", CardColor.YELLOW),
    NO_SHOW("no_show", CardColor.RED),
    ORGANIZER_NO_SHOW("organizer_no_show", CardColor.RED),
    ;

    companion object {
        fun fromKey(key: String): CardReason? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Cómo va [card]: [progress] partidos verificados de [goal] que pide su color.
 * [clearedBy] es el partido con el que se limpió; null = sigue activa.
 */
data class CardStanding(
    val card: CardRecord,
    val progress: Int,
    val goal: Int,
    val clearedBy: UUID?,
)

/**
 * Limpieza de tarjetas (capa 3c). No se guarda: se calcula al leer, sobre los
 * partidos verificados de la 3b (los que dieron puntos base), así que la
 * anti-trampa es la de la capa 3a.
 *
 * Las tarjetas hacen fila: no revocadas, ordenadas por `countsFrom` y luego por
 * `issuedAt`. Cada partido, en orden cronológico, se lo lleva la primera tarjeta
 * sin limpiar que empezó a contar ANTES de su inicio (estricto: un partido que
 * empieza justo en `countsFrom` no cuenta). Así dos amarillas piden 2 + 2
 * partidos y amarilla + roja, 2 + 4.
 */
object CardRules {

    /** Orden de la fila; el id solo desempata para que el resultado sea estable. */
    val QUEUE_ORDER: Comparator<CardRecord> =
        compareBy<CardRecord>({ it.countsFrom }, { it.issuedAt }, { it.id.toString() })

    /** Partidos verificados que limpian una tarjeta de [color] en este perfil. */
    fun goal(color: CardColor, rules: GameRules): Int = when (color) {
        CardColor.YELLOW -> rules.yellowCardClearMatches
        CardColor.RED -> rules.redCardClearMatches
    }

    /**
     * El estado de cada tarjeta no revocada de [cards] (en el orden de la fila),
     * repartiendo [matches] entre ellas. Las revocadas no aparecen ni consumen
     * partidos. [matches] son los partidos verificados de UN jugador, el dueño
     * de las tarjetas.
     */
    fun standings(cards: List<CardRecord>, matches: List<VerifiedMatch>, rules: GameRules): List<CardStanding> {
        val queue = cards.filter { it.revokedAt == null }.sortedWith(QUEUE_ORDER)
        val goals = queue.map { goal(it.reason.color, rules) }
        val progress = IntArray(queue.size)
        val clearedBy = arrayOfNulls<UUID>(queue.size)
        for (match in matches.sortedWith(BadgeRules.CHRONOLOGICAL)) {
            val i = queue.indices.firstOrNull { clearedBy[it] == null && queue[it].countsFrom.isBefore(match.scheduledAt) }
                ?: continue
            progress[i]++
            if (progress[i] >= goals[i]) clearedBy[i] = match.convocatoryId
        }
        return queue.mapIndexed { i, card -> CardStanding(card, progress[i], goals[i], clearedBy[i]) }
    }
}
