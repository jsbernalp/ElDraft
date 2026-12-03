package com.eldraft.backend.service

import java.time.LocalDate
import java.util.UUID
import java.util.zip.CRC32
import kotlin.random.Random

/** Nivel de un reto; [key] es el `slot` que se guarda y viaja al cliente. */
enum class QuestTier(val key: String, val points: Int) {
    EASY("easy", 5),
    MEDIUM("medium", 10),
    HARD("hard", 15);

    companion object {
        fun fromKey(key: String): QuestTier? = entries.firstOrNull { it.key == key }
    }
}

/** Familia de un reto: un jugador nunca recibe dos de la misma en una semana. */
enum class QuestFamily(val stage: EvaluationStage) {
    PLAY(EvaluationStage.BASE),
    EARLY(EvaluationStage.BASE),
    NEW_VENUE(EvaluationStage.BASE),
    FAIR_PLAY(EvaluationStage.SPORTSMANSHIP),
}

/** Catálogo de retos (capa 3b). [key] es lo que se guarda y viaja al cliente. */
enum class QuestKey(val key: String, val tier: QuestTier, val family: QuestFamily, val goal: Int) {
    PLAY_1("play_1", QuestTier.EASY, QuestFamily.PLAY, 1),
    EARLY_1("early_1", QuestTier.EASY, QuestFamily.EARLY, 1),
    PLAY_2("play_2", QuestTier.MEDIUM, QuestFamily.PLAY, 2),
    NEW_VENUE_1("new_venue_1", QuestTier.MEDIUM, QuestFamily.NEW_VENUE, 1),
    FAIR_PLAY_1("fair_play_1", QuestTier.MEDIUM, QuestFamily.FAIR_PLAY, 1),
    PLAY_3("play_3", QuestTier.HARD, QuestFamily.PLAY, 3),
    EARLY_2("early_2", QuestTier.HARD, QuestFamily.EARLY, 2),
    FAIR_PLAY_2("fair_play_2", QuestTier.HARD, QuestFamily.FAIR_PLAY, 2),
    NEW_VENUE_2("new_venue_2", QuestTier.HARD, QuestFamily.NEW_VENUE, 2);

    companion object {
        fun fromKey(key: String): QuestKey? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Las reglas de los retos de la semana (capa 3b), puras. Tres retos por jugador
 * y semana: uno por nivel y de familias distintas, así que como mucho suman
 * 5 + 10 + 15 = 30 puntos por semana de retos.
 */
object QuestRules {
    /** Reto de Deportividad: promedio recibido en un partido desde esto. */
    const val FAIR_PLAY_FROM = 4.5

    fun points(tier: QuestTier): Int = tier.points

    /**
     * Los 3 retos de [playerId] para la semana [weekStart], en orden fácil,
     * media, difícil. Determinista: cada nivel elige entre los de su nivel cuya
     * familia no salió todavía, con CRC32 de jugador, semana y nivel (y no con
     * `hashCode`, que no promete ser estable). Siempre hay opción: fácil tiene 2
     * familias, media 3 y difícil 4.
     *
     * El CRC32 pasa por [mix] antes del módulo: el CRC es lineal, y como "easy"
     * y "hard" miden lo mismo, la paridad de sus dos valores sale siempre
     * amarrada; sin mezclar, `early_2` no le salía a nadie y solo 5 de las 10
     * combinaciones posibles eran alcanzables (lo fija QuestRulesTest).
     */
    fun assign(playerId: UUID, weekStart: LocalDate): List<QuestKey> {
        val used = mutableSetOf<QuestFamily>()
        return QuestTier.entries.map { tier ->
            val options = QuestKey.entries.filter { it.tier == tier && it.family !in used }
            val pick = options[(mix(seed(playerId, weekStart, tier)) % options.size).toInt()]
            used += pick.family
            pick
        }
    }

    /** CRC32 (0..2³²−1) de "jugador|semana|nivel" en UTF-8. */
    fun seed(playerId: UUID, weekStart: LocalDate, tier: QuestTier): Long {
        val crc = CRC32()
        crc.update("$playerId|$weekStart|${tier.key}".toByteArray(Charsets.UTF_8))
        return crc.value
    }

    /**
     * Finalizador de 32 bits de MurmurHash3 (fmix32), sobre los 32 bits bajos
     * de [value]: rompe la linealidad del CRC. Devuelve 0..2³²−1.
     */
    fun mix(value: Long): Long {
        var h = value.toInt()
        h = h xor (h ushr 16)
        h *= 0x85ebca6b.toInt()
        h = h xor (h ushr 13)
        h *= 0xc2b2ae35.toInt()
        h = h xor (h ushr 16)
        return h.toLong() and 0xffffffffL
    }

    /**
     * True si [keys] es un juego de retos que [assign] podría dar: tres, uno por
     * nivel, de familias distintas. El orden no importa.
     */
    fun validSet(keys: List<QuestKey>): Boolean =
        keys.size == QuestTier.entries.size &&
            keys.map { it.tier }.toSet() == QuestTier.entries.toSet() &&
            keys.map { it.family }.toSet().size == keys.size

    /** Todos los juegos válidos ([validSet]), cada uno en orden fácil, media, difícil. */
    fun allValidSets(): List<List<QuestKey>> {
        val byTier = QuestTier.entries.map { tier -> QuestKey.entries.filter { it.tier == tier } }
        return byTier.fold(listOf(emptyList<QuestKey>())) { acc, options ->
            acc.flatMap { partial -> options.map { partial + it } }
        }.filter(::validSet)
    }

    /**
     * Un juego válido al azar distinto de [exclude] (comparado sin orden). Solo
     * para el perfil de pruebas ("Cambiar mis retos"): la asignación de verdad es
     * la determinista de [assign].
     */
    fun randomValidSet(exclude: List<QuestKey>, random: Random): List<QuestKey> {
        val current = exclude.toSet()
        val options = allValidSets().filter { it.toSet() != current }
        return options[random.nextInt(options.size)]
    }

    /**
     * Avance de [key] en la semana [weekStart]. Un partido cuenta en la semana de
     * su primer escaneo ([VerifiedMatch.firstScanAt]); [history] son todos los
     * partidos verificados del jugador (la cancha nueva se compara contra lo que
     * jugó antes, de cualquier semana).
     */
    fun progress(key: QuestKey, history: List<VerifiedMatch>, weekStart: LocalDate): Int {
        fun inWeek(m: VerifiedMatch) = SeasonCalendar.weekStartOf(m.firstScanAt) == weekStart
        return when (key.family) {
            QuestFamily.PLAY -> history.count(::inWeek)
            QuestFamily.EARLY -> history.count { inWeek(it) && BadgeRules.isEarly(it) }
            QuestFamily.NEW_VENUE -> Venues.newVenues(history).count(::inWeek)
            QuestFamily.FAIR_PLAY -> history.count {
                inWeek(it) && BadgeRules.atLeast(it.sportsmanshipScore, FAIR_PLAY_FROM)
            }
        }
    }
}
