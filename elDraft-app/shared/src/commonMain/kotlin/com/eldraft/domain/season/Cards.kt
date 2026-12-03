package com.eldraft.domain.season

import com.eldraft.data.models.PlayerCard
import com.eldraft.data.models.Season
import kotlinx.datetime.LocalDateTime

/*
 * Tarjetas (capa 3c), compartidas por Android e iOS.
 *
 * Las claves del backend se leen de forma tolerante, como en Badges.kt: una
 * tarjeta cuyo color o motivo este cliente no conoce (un backend más nuevo) se
 * DESCARTA, porque no hay color, ícono ni frase con que pintarla.
 */

/** Color de una tarjeta. [key] es el valor del backend. */
enum class CardColor(val key: String) {
    YELLOW("yellow"),
    RED("red");

    companion object {
        /** Null si la clave no se conoce. */
        fun fromKey(key: String?): CardColor? = entries.firstOrNull { it.key == key }
    }
}

/** Por qué se sacó la tarjeta. [key] es el valor del backend. */
enum class CardReason(val key: String) {
    /** Amarilla: como organizador, canceló el partido tarde. */
    LATE_CANCEL("late_cancel"),

    /** Amarilla: estando aprobado, se retiró tarde del partido. */
    LATE_WITHDRAW("late_withdraw"),

    /** Roja: el organizador declaró que no se presentó. */
    NO_SHOW("no_show"),

    /** Roja: los jugadores coincidieron en que el organizador no llegó. */
    ORGANIZER_NO_SHOW("organizer_no_show");

    companion object {
        /** Null si la clave no se conoce. */
        fun fromKey(key: String?): CardReason? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Una tarjeta activa tal como se pinta.
 *
 * - [progress] acotado a 0..[goal]: partidos jugados de los [goal] que la limpian.
 * - [remaining]: partidos que faltan para limpiarla (nunca negativo).
 * - [format]: "Fútbol 5"…, null si el partido ya no se encuentra.
 * - [matchDate]: fecha del partido que la causó, ISO "yyyy-MM-dd"; null si no se conoce.
 */
data class CardView(
    val id: String,
    val color: CardColor,
    val reason: CardReason,
    val progress: Int,
    val goal: Int,
    val format: String?,
    val matchDate: String?,
) {
    val remaining: Int get() = (goal - progress).coerceAtLeast(0)

    companion object {
        /** Vista de una tarjeta; null si el color o el motivo no se conocen. */
        fun of(card: PlayerCard): CardView? {
            val color = CardColor.fromKey(card.color) ?: return null
            val reason = CardReason.fromKey(card.reason) ?: return null
            val goal = card.goal.coerceAtLeast(0)
            return CardView(
                id = card.id,
                color = color,
                reason = reason,
                progress = card.progress.coerceIn(0, goal),
                goal = goal,
                format = card.format,
                matchDate = datePart(card.matchScheduledAt),
            )
        }

        private fun datePart(iso: String?): String? =
            iso?.let { runCatching { LocalDateTime.parse(it).date.toString() }.getOrNull() }
    }
}

/**
 * Cuántas tarjetas activas tiene un jugador, por color: el chip del perfil y de
 * la lista de postulantes. Los colores desconocidos no cuentan.
 */
data class CardTally(val yellow: Int, val red: Int) {
    val isEmpty: Boolean get() = yellow == 0 && red == 0

    companion object {
        /** Desde `PlayerProfile.cards` o `PostulantSummary.cards`. */
        fun of(keys: List<String>): CardTally {
            val colors = keys.mapNotNull { CardColor.fromKey(it) }
            return CardTally(
                yellow = colors.count { it == CardColor.YELLOW },
                red = colors.count { it == CardColor.RED },
            )
        }
    }
}

/**
 * Aviso de tarjeta nueva: lo que la app muestra una vez al entrar.
 *
 * - [color] / [reason]: los de la tarjeta que se cuenta (ver `DisciplineView.of`).
 * - [ids]: todas las no vistas, de ambos colores; se marcan vistas al cerrar el aviso.
 */
data class CardNotice(
    val color: CardColor,
    val reason: CardReason,
    val ids: List<String>,
)

/** Una tarjeta sin ver, con lo mínimo para recalcular el aviso (ver [DisciplineView.pendingNotice]). */
data class UnseenCard(
    val id: String,
    val color: CardColor,
    val reason: CardReason,
    val issuedAt: String?,
)

/**
 * La disciplina del jugador en "Tu temporada".
 *
 * - [cards]: tarjetas activas conocidas, la más antigua primero (el orden del backend).
 * - [notice]: aviso pendiente, null si no hay ninguna sin ver.
 * - [unseen]: las tarjetas sin ver que originan [notice]; base de [pendingNotice].
 */
data class DisciplineView(
    val cards: List<CardView>,
    val notice: CardNotice?,
    val unseen: List<UnseenCard> = emptyList(),
) {
    val isEmpty: Boolean get() = cards.isEmpty()

    /**
     * El aviso que sigue pendiente tras cerrar los ids de [dismissed] en esta sesión.
     * Se recalcula solo con las tarjetas sin ver que no están cerradas: si llegó una
     * nueva después de cerrar, el aviso trae solo la nueva. Null si no queda ninguna.
     * Ids cerrados que ya no existen no afectan.
     */
    fun pendingNotice(dismissed: Set<String>): CardNotice? =
        notice(unseen.filter { it.id !in dismissed })

    companion object {
        /**
         * Null si la temporada no trae `discipline` (backend anterior a la capa 3c o
         * consulta fallida): no se pinta nada ni se avisa.
         */
        fun of(season: Season): DisciplineView? {
            val discipline = season.discipline ?: return null
            val known = discipline.cards.mapNotNull { card -> CardView.of(card)?.let { card to it } }
            val unseen = known.filter { !it.first.seen }
                .map { (card, view) -> UnseenCard(view.id, view.color, view.reason, card.issuedAt) }
            return DisciplineView(
                cards = known.map { it.second },
                notice = notice(unseen),
                unseen = unseen,
            )
        }

        /**
         * Gana la roja: si hay alguna roja sin ver, el aviso es rojo; si no, amarillo.
         * El motivo es el de la más reciente (por `issuedAt`) de ese color.
         */
        private fun notice(unseen: List<UnseenCard>): CardNotice? {
            if (unseen.isEmpty()) return null
            val color = if (unseen.any { it.color == CardColor.RED }) CardColor.RED else CardColor.YELLOW
            // Las fechas ISO se ordenan como texto; sin fecha cuenta como la más vieja.
            val latest = unseen.filter { it.color == color }
                .maxWith(compareBy<UnseenCard>({ it.issuedAt != null }, { it.issuedAt }))
            return CardNotice(color = color, reason = latest.reason, ids = unseen.map { it.id })
        }
    }
}
