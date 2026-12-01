package com.eldraft.domain.season

import com.eldraft.data.models.Badge
import com.eldraft.data.models.MatchBadges
import com.eldraft.data.models.Quest
import com.eldraft.data.models.Season

/*
 * Insignias y retos de la semana (capa 3b), compartidos por Android e iOS.
 *
 * Igual que en Season.kt, las claves del backend se leen de forma tolerante: una
 * clave que este cliente no conoce (un backend más nuevo) cae en UNKNOWN. Las
 * vistas de insignias DESCARTAN las desconocidas (no hay nombre, ícono ni frase
 * que pintar); los retos desconocidos se conservan con QuestKey.UNKNOWN para que
 * la UI los pinte genéricos (sus números siguen valiendo).
 */

/** Catálogo de insignias. [key] es el valor del backend; [goal], la meta por defecto. */
enum class BadgeKey(val key: String, val goal: Int) {
    /** Primer partido verificado de la temporada. */
    DEBUT("debut", 1),

    /** Entró a un partido menos de 60 min antes del inicio. */
    SALVAVIDAS("salvavidas", 1),

    /** Jugó en 5 canchas distintas (a más de 300 m entre sí). */
    TROTAMUNDOS("trotamundos", 5),

    /** 10 partidos de ambiente "Recocha". */
    RECOCHERO("recochero", 10),

    /** Escaneó antes de la hora en 5 partidos. */
    PUNTUAL("puntual", 5),

    /** 10 partidos postulado como "Arquero". */
    MURO("muro", 10),

    /** Organizó 10 partidos jugados. */
    ORGANIZADOR_DE_HIERRO("organizador_de_hierro", 10),

    /** 10 partidos con Deportividad recibida ≥ 4,8. */
    COMPANERO_DE_ORO("companero_de_oro", 10),

    /** 3 partidos que empiezan antes de las 8:00. */
    MADRUGADOR("madrugador", 3),

    UNKNOWN("", 0);

    companion object {
        /** Las 9 conocidas, en el orden del catálogo. */
        val catalog: List<BadgeKey> get() = entries.filter { it != UNKNOWN }

        fun fromKey(key: String?): BadgeKey =
            entries.firstOrNull { it != UNKNOWN && it.key == key } ?: UNKNOWN

        /**
         * Claves crudas → insignias conocidas, en el orden recibido y sin repetir.
         * Para `Season.unseenBadges`, `PlayerProfile.badges` y el resumen.
         */
        fun parseAll(keys: List<String>): List<BadgeKey> =
            keys.map { fromKey(it) }.filter { it != UNKNOWN }.distinct()
    }
}

/** Nivel de un reto. [key] es el `slot` del backend; [points], lo que da completarlo. */
enum class QuestTier(val key: String, val points: Int) {
    EASY("easy", 5),
    MEDIUM("medium", 10),
    HARD("hard", 15),
    UNKNOWN("", 0);

    companion object {
        fun fromKey(key: String?): QuestTier =
            entries.firstOrNull { it != UNKNOWN && it.key == key } ?: UNKNOWN
    }
}

/** Familia de un reto: qué hay que hacer. Sirve para elegir ícono sin mirar la clave. */
enum class QuestFamily {
    /** Jugar partidos verificados. */
    PLAY,

    /** Escanear antes de la hora de inicio. */
    EARLY,

    /** Jugar en una cancha nueva para ti. */
    NEW_VENUE,

    /** Recibir Deportividad ≥ 4,5 en un partido. */
    FAIR_PLAY,

    UNKNOWN,
}

/** Catálogo de retos. [key] es el valor del backend; [goal], la meta por defecto. */
enum class QuestKey(val key: String, val tier: QuestTier, val family: QuestFamily, val goal: Int) {
    PLAY_1("play_1", QuestTier.EASY, QuestFamily.PLAY, 1),
    EARLY_1("early_1", QuestTier.EASY, QuestFamily.EARLY, 1),
    PLAY_2("play_2", QuestTier.MEDIUM, QuestFamily.PLAY, 2),
    NEW_VENUE_1("new_venue_1", QuestTier.MEDIUM, QuestFamily.NEW_VENUE, 1),
    FAIR_PLAY_1("fair_play_1", QuestTier.MEDIUM, QuestFamily.FAIR_PLAY, 1),
    PLAY_3("play_3", QuestTier.HARD, QuestFamily.PLAY, 3),
    EARLY_2("early_2", QuestTier.HARD, QuestFamily.EARLY, 2),
    FAIR_PLAY_2("fair_play_2", QuestTier.HARD, QuestFamily.FAIR_PLAY, 2),
    NEW_VENUE_2("new_venue_2", QuestTier.HARD, QuestFamily.NEW_VENUE, 2),
    UNKNOWN("", QuestTier.UNKNOWN, QuestFamily.UNKNOWN, 0);

    companion object {
        fun fromKey(key: String?): QuestKey =
            entries.firstOrNull { it != UNKNOWN && it.key == key } ?: UNKNOWN
    }
}

/** Estado de las insignias de un partido en el resumen. [key] es el valor del backend. */
enum class MatchBadgesStatus(val key: String) {
    /** Aún no se evalúan: son las que están en juego si el partido llega a 4. */
    PENDING("pending"),

    /** Ya se evaluaron: son las que se ganaron con este partido. */
    AWARDED("awarded"),

    UNKNOWN("");

    companion object {
        fun fromKey(key: String?): MatchBadgesStatus =
            entries.firstOrNull { it != UNKNOWN && it.key == key } ?: UNKNOWN
    }
}

/**
 * Una insignia tal como se pinta en la rejilla y en su hoja de detalle.
 *
 * - [progress] va acotado a 0..[goal] y es [goal] si ya se ganó.
 * - [fraction]: avance de 0 a 1 para la barra ("3/10" → 0,3); 1 si ganada.
 * - [remaining]: cuánto falta (0 si ganada).
 * - [isNew]: ganada y la app aún no la celebró.
 */
data class BadgeView(
    val key: BadgeKey,
    val goal: Int,
    val progress: Int,
    val earned: Boolean,
    val earnedAt: String?,
    val convocatoryId: String?,
    val seen: Boolean,
) {
    val fraction: Float
        get() = when {
            earned -> 1f
            goal <= 0 -> 0f
            else -> (progress.toFloat() / goal).coerceIn(0f, 1f)
        }

    val remaining: Int get() = if (earned) 0 else (goal - progress).coerceAtLeast(0)

    val isNew: Boolean get() = earned && !seen

    companion object {
        /** Vista de una insignia; null si la clave no se conoce. */
        fun of(badge: Badge): BadgeView? {
            val key = BadgeKey.fromKey(badge.key)
            if (key == BadgeKey.UNKNOWN) return null
            val goal = if (badge.goal > 0) badge.goal else key.goal
            return BadgeView(
                key = key,
                goal = goal,
                progress = if (badge.earned) goal else badge.progress.coerceIn(0, goal),
                earned = badge.earned,
                earnedAt = badge.earnedAt,
                convocatoryId = badge.convocatoryId,
                seen = badge.seen,
            )
        }

        /**
         * La rejilla de insignias: primero las ganadas, de la más antigua a la más
         * nueva (las fechas ISO se ordenan como texto); luego las bloqueadas, de
         * más a menos avance. Empates en el orden del catálogo. Sin desconocidas
         * ni repetidas.
         */
        fun of(badges: List<Badge>): List<BadgeView> {
            val views = badges.mapNotNull { of(it) }.distinctBy { it.key }
            val earned = views.filter { it.earned }
                .sortedWith(compareBy<BadgeView>({ it.earnedAt == null }, { it.earnedAt }, { it.key.ordinal }))
            val locked = views.filter { !it.earned }
                .sortedWith(compareByDescending<BadgeView> { it.fraction }.thenBy { it.key.ordinal })
            return earned + locked
        }

        /** Ganadas sin celebrar, de la más antigua a la más nueva: la cola de celebración. */
        fun newOnes(views: List<BadgeView>): List<BadgeKey> =
            views.filter { it.isNew }
                .sortedWith(compareBy<BadgeView>({ it.earnedAt == null }, { it.earnedAt }, { it.key.ordinal }))
                .map { it.key }
    }
}

/**
 * Un reto de la semana tal como se pinta (una barra de la tarjeta "Retos de la
 * semana").
 *
 * - [tier] sale del `slot`; si no se conoce, del catálogo de la clave.
 * - [progress] acotado a 0..[goal]; es [goal] si ya se completó.
 * - [completed]: el backend ya lo cerró y sumó [points].
 * - [fraction]: avance de 0 a 1 para la barra.
 */
data class QuestView(
    val key: QuestKey,
    val tier: QuestTier,
    val goal: Int,
    val progress: Int,
    val points: Int,
    val completedAt: String?,
) {
    val family: QuestFamily get() = key.family

    val completed: Boolean get() = completedAt != null

    val fraction: Float
        get() = when {
            completed -> 1f
            goal <= 0 -> 0f
            else -> (progress.toFloat() / goal).coerceIn(0f, 1f)
        }

    val remaining: Int get() = if (completed) 0 else (goal - progress).coerceAtLeast(0)

    companion object {
        fun of(quest: Quest): QuestView {
            val key = QuestKey.fromKey(quest.key)
            val tier = QuestTier.fromKey(quest.slot).takeIf { it != QuestTier.UNKNOWN } ?: key.tier
            val goal = if (quest.goal > 0) quest.goal else key.goal
            val completed = quest.completedAt != null
            return QuestView(
                key = key,
                tier = tier,
                goal = goal,
                progress = if (completed) goal else quest.progress.coerceIn(0, goal.coerceAtLeast(0)),
                points = if (quest.points > 0) quest.points else tier.points,
                completedAt = quest.completedAt,
            )
        }
    }
}

/**
 * La tarjeta "Retos de la semana" de "Tu temporada".
 *
 * - [quests]: fácil → medio → difícil (los de nivel desconocido al final).
 * - [earnedPoints] / [totalPoints]: puntos de los retos completados / de los 3.
 * - [daysLeft]: días que quedan de la semana contando hoy (igual que la racha);
 *   null si no se conocen las fechas.
 */
data class SeasonQuestsView(
    val quests: List<QuestView>,
    val earnedPoints: Int,
    val totalPoints: Int,
    val completedCount: Int,
    val daysLeft: Int?,
) {
    val allCompleted: Boolean get() = quests.isNotEmpty() && completedCount == quests.size

    companion object {
        /** Null si la temporada no trae retos (backend anterior a la capa 3b): la tarjeta no se pinta. */
        fun of(season: Season): SeasonQuestsView? {
            if (season.quests.isEmpty()) return null
            val quests = season.quests.map { QuestView.of(it) }.sortedBy { it.tier.ordinal }
            return SeasonQuestsView(
                quests = quests,
                earnedPoints = quests.filter { it.completed }.sumOf { it.points },
                totalPoints = quests.sumOf { it.points },
                completedCount = quests.count { it.completed },
                daysLeft = StreakView.daysLeft(season.today, season.weekEnd),
            )
        }
    }
}

/**
 * La fila "Insignias N/9" de "Tu temporada" y la cola de celebración.
 *
 * - [unseen]: ganadas que la app aún no celebró, de la más antigua a la más
 *   nueva, solo las conocidas. Al cerrar la celebración se marcan vistas.
 */
data class SeasonBadgesView(
    val earned: Int,
    val total: Int,
    val unseen: List<BadgeKey>,
) {
    val hasUnseen: Boolean get() = unseen.isNotEmpty()

    companion object {
        /**
         * Null si la temporada no trae insignias (`badgesTotal` ausente o 0: backend
         * anterior a la capa 3b): la fila no se pinta y no hay a dónde ir con "Ver todas".
         */
        fun of(season: Season): SeasonBadgesView? {
            val total = season.badgesTotal
            if (total <= 0) return null
            return SeasonBadgesView(
                earned = season.badgesEarned.coerceIn(0, total),
                total = total,
                unseen = BadgeKey.parseAll(season.unseenBadges),
            )
        }
    }
}

/**
 * Las insignias del partido en el resumen.
 *
 * - [isProjection]: con PENDING son las que están "en juego" si el partido llega
 *   a 4; con AWARDED, las que se ganaron con este partido.
 */
data class MatchBadgesView(
    val status: MatchBadgesStatus,
    val keys: List<BadgeKey>,
) {
    val isProjection: Boolean get() = status == MatchBadgesStatus.PENDING

    /**
     * Las ganadas con este partido que siguen sin celebrar, en el orden del
     * resumen. [unseen] son las no vistas del jugador (`SeasonBadgesView.unseen`
     * o `BadgeView.newOnes`). Vacía mientras esté en juego.
     */
    fun toCelebrate(unseen: List<BadgeKey>): List<BadgeKey> =
        if (status != MatchBadgesStatus.AWARDED) emptyList() else keys.filter { it in unseen }

    companion object {
        /**
         * Null si no hay nada que mostrar: el resumen no trae el bloque, el estado
         * no se conoce o no queda ninguna insignia conocida (awarded con [] cuando
         * el partido no llegó a 4 o quedó topado).
         */
        fun of(badges: MatchBadges?): MatchBadgesView? {
            if (badges == null) return null
            val status = MatchBadgesStatus.fromKey(badges.status)
            if (status == MatchBadgesStatus.UNKNOWN) return null
            val keys = BadgeKey.parseAll(badges.keys)
            if (keys.isEmpty()) return null
            return MatchBadgesView(status, keys)
        }
    }
}
