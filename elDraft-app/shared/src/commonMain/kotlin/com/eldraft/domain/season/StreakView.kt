package com.eldraft.domain.season

import com.eldraft.data.models.Season
import com.eldraft.data.models.SeasonStreak
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/** En qué punto está la racha esta semana. */
enum class StreakStatus {
    /** Ya jugó esta semana: la racha está asegurada hasta el cierre del lunes. */
    SECURED,

    /** Tiene racha, no ha jugado, pero un comodín la salvaría al cerrar. */
    AT_RISK_COVERED,

    /** Tiene racha, no ha jugado y no le quedan comodines: se rompe si no juega. */
    AT_RISK,

    /** Sin racha y sin jugar esta semana: toca empezar. */
    START,
}

/**
 * La racha tal como se muestra, compartida por Android e iOS.
 *
 * El backend manda en `SeasonStreak.current` solo las semanas YA CERRADAS; la
 * semana en curso suma al cerrarse el lunes. Para que jugar se note al instante,
 * la racha visible ([streak]) suma 1 si el jugador ya jugó esta semana.
 *
 * - [best]: récord, nunca menor que [streak].
 * - [freezes] / [maxFreezes]: comodines (se gastan solos al cerrar la semana).
 * - [playsToNextFreeze]: semanas jugadas que faltan para ganar el próximo
 *   comodín; 0 si esta semana ya lo aseguró (se entrega al cerrar); null si ya
 *   tiene el máximo.
 * - [daysLeft]: días que quedan de la semana contando hoy (lunes 7, domingo 1);
 *   null si no se conocen las fechas (p. ej. en el resumen del partido).
 */
data class StreakView(
    val streak: Int,
    val best: Int,
    val freezes: Int,
    val maxFreezes: Int,
    val thisWeekPlayed: Boolean,
    val status: StreakStatus,
    val playsToNextFreeze: Int?,
    val daysLeft: Int?,
) {
    companion object {
        /** Vista de la racha; [today] y [weekEnd] en "yyyy-MM-dd" solo para [daysLeft]. */
        fun of(streak: SeasonStreak, today: String? = null, weekEnd: String? = null): StreakView {
            val played = streak.thisWeekPlayed
            val visible = streak.current + if (played) 1 else 0
            val status = when {
                played -> StreakStatus.SECURED
                streak.current <= 0 -> StreakStatus.START
                streak.freezes > 0 -> StreakStatus.AT_RISK_COVERED
                else -> StreakStatus.AT_RISK
            }
            return StreakView(
                streak = visible,
                best = maxOf(streak.best, visible),
                freezes = streak.freezes,
                maxFreezes = streak.maxFreezes,
                thisWeekPlayed = played,
                status = status,
                playsToNextFreeze = playsToNextFreeze(streak),
                daysLeft = daysLeft(today, weekEnd),
            )
        }

        /** Vista de la racha de "Tu temporada", con los días que quedan de la semana. */
        fun of(season: Season): StreakView = of(season.streak, season.today, season.weekEnd)

        /**
         * Se gana un comodín cuando la racha CERRADA queda en múltiplo de
         * `weeksPerFreeze`. Con 3 cerradas: si ya jugó esta semana, al cerrar
         * llega a 4 → 0; si no, le falta 1. Con 4 cerradas sin jugar → 4.
         */
        private fun playsToNextFreeze(streak: SeasonStreak): Int? {
            if (streak.weeksPerFreeze <= 0 || streak.freezes >= streak.maxFreezes) return null
            val progress = streak.current.coerceAtLeast(0) % streak.weeksPerFreeze
            val thisWeek = if (streak.thisWeekPlayed) 1 else 0
            return streak.weeksPerFreeze - progress - thisWeek
        }

        /** Días que quedan de la semana contando hoy; también lo usa `SeasonQuestsView`. */
        internal fun daysLeft(today: String?, weekEnd: String?): Int? {
            if (today == null || weekEnd == null) return null
            return runCatching {
                (LocalDate.parse(today).daysUntil(LocalDate.parse(weekEnd)) + 1).coerceAtLeast(0)
            }.getOrNull()
        }
    }
}
