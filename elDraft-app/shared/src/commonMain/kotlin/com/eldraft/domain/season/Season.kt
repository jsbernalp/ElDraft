package com.eldraft.domain.season

/*
 * Lectura tolerante de los textos que el backend manda en la temporada (capa 3a).
 * Un valor que este cliente no conoce (un backend más nuevo) cae en UNKNOWN en
 * vez de romper la decodificación: la UI decide si lo oculta o lo pinta genérico.
 */

/** Por qué se ganaron unos puntos de confianza. [key] es el valor del backend. */
enum class PointReason(val key: String) {
    /** Asistencia validada por QR (+20). */
    ATTENDANCE("attendance"),

    /** Escaneó antes de la hora de inicio (+10). */
    EARLY_ARRIVAL("early_arrival"),

    /** Organizó un partido jugado sin cancelar (+15). */
    ORGANIZED("organized"),

    /** Deportividad recibida de los compañeros (+10 / +5). La UI la rotula "Deportividad". */
    SPORTSMANSHIP("sportsmanship"),

    /**
     * Completó un reto de la semana (capa 3b: +5 / +10 / +15). El backend manda
     * quest_easy | quest_medium | quest_hard; se reconoce por el prefijo [key].
     */
    QUEST("quest_"),

    UNKNOWN("");

    companion object {
        fun fromKey(key: String?): PointReason {
            if (key == null) return UNKNOWN
            entries.firstOrNull { it != UNKNOWN && it != QUEST && it.key == key }?.let { return it }
            return if (key.startsWith(QUEST.key) && key.length > QUEST.key.length) QUEST else UNKNOWN
        }
    }
}

/** Estado de los puntos de un partido en el resumen. [key] es el valor del backend. */
enum class MatchPointsStatus(val key: String) {
    /** Aún no se liquida (cierra a inicio + 45 min): las líneas son la proyección. */
    PENDING("pending"),

    /** Ya liquidado: las líneas son lo otorgado. */
    AWARDED("awarded"),

    /** Se liquidó con menos asistencias validadas que el mínimo: no da puntos. */
    NOT_ENOUGH_PLAYERS("not_enough_players"),

    /** El jugador ya tenía 2 partidos con puntos ese día. */
    DAILY_CAP("daily_cap"),

    /** El partido se canceló. */
    CANCELLED("cancelled"),

    UNKNOWN("");

    companion object {
        fun fromKey(key: String?): MatchPointsStatus =
            entries.firstOrNull { it != UNKNOWN && it.key == key } ?: UNKNOWN
    }
}

/** Cómo se pinta una semana en la franja de "Tu temporada". [key] es el valor del backend. */
enum class WeekMark(val key: String) {
    /** La semana en curso: se pinta según `SeasonStreak.thisWeekPlayed`. */
    CURRENT("current"),
    PLAYED("played"),

    /** No jugó y el comodín salvó la racha. */
    FROZEN("frozen"),
    MISSED("missed"),

    /** Anterior al lanzamiento de la temporada. */
    NONE("none"),

    UNKNOWN("");

    companion object {
        fun fromKey(key: String?): WeekMark =
            entries.firstOrNull { it != UNKNOWN && it.key == key } ?: UNKNOWN
    }
}
