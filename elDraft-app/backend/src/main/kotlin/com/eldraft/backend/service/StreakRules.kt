package com.eldraft.backend.service

/** Cómo cerró una semana para un jugador; [key] es lo que se guarda en `streak_weeks`. */
enum class StreakOutcome(val key: String) {
    /** Hubo al menos una asistencia verificada: la racha sube. */
    PLAYED("played"),
    /** No jugó pero tenía comodín: se gasta y la racha se conserva. */
    FROZEN("frozen"),
    /** No jugó ni tenía comodín: la racha vuelve a 0. */
    BROKEN("broken");

    companion object {
        fun fromKey(key: String): StreakOutcome? = entries.firstOrNull { it.key == key }
    }
}

/** Racha, récord y comodines de un jugador. */
data class StreakState(val current: Int, val best: Int, val freezes: Int)

/** El cierre de una semana: qué pasó y cómo queda la ficha. */
data class StreakStep(val outcome: StreakOutcome, val after: StreakState)

/**
 * Las reglas de la racha semanal (capa 3a), puras. El comodín es automático:
 * se gasta solo al cerrar una semana sin jugar, no hay botón "Usar".
 */
object StreakRules {
    /** Comodines con los que arranca toda ficha (default de la columna). */
    const val INITIAL_FREEZES = 1
    const val MAX_FREEZES = 2

    /** Cada cuántas semanas de racha se gana un comodín. */
    const val WEEKS_PER_FREEZE = 4

    /**
     * Cierra una semana. Null = sin cambio: con racha 0 y sin jugar no hay nada
     * que evaluar ni comodín que gastar.
     *
     * - Jugó: racha + 1, récord al día, y si la racha queda en múltiplo de
     *   [WEEKS_PER_FREEZE] gana un comodín (máximo [MAX_FREEZES]).
     * - No jugó con comodín: lo gasta; la racha ni sube ni se rompe.
     * - No jugó sin comodín: la racha vuelve a 0 (el récord se queda).
     */
    fun next(state: StreakState, played: Boolean): StreakStep? {
        if (played) {
            val streak = state.current + 1
            val earned = streak % WEEKS_PER_FREEZE == 0
            val freezes = if (earned) (state.freezes + 1).coerceAtMost(MAX_FREEZES) else state.freezes
            return StreakStep(
                StreakOutcome.PLAYED,
                StreakState(current = streak, best = maxOf(state.best, streak), freezes = freezes),
            )
        }
        if (state.current == 0) return null
        if (state.freezes > 0) {
            return StreakStep(StreakOutcome.FROZEN, state.copy(freezes = state.freezes - 1))
        }
        return StreakStep(StreakOutcome.BROKEN, state.copy(current = 0))
    }
}
