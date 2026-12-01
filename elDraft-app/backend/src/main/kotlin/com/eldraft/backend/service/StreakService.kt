package com.eldraft.backend.service

import com.eldraft.backend.notifications.GamificationNotifier
import com.eldraft.backend.notifications.PushCopy
import com.eldraft.backend.repository.StreakRepository
import com.eldraft.backend.repository.TrustPointsRepository
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Racha semanal (capa 3a): el cierre de cada semana y el aviso de "racha en
 * peligro". Ambos corren desde el Scheduler.
 *
 * El cierre es idempotente y retomable: `weekly_closures` marca qué semanas
 * terminaron, y cada jugador se aplica con una fila única jugador+semana, así
 * que reiniciar a mitad solo procesa a los que faltan.
 */
class StreakService(
    private val streaks: StreakRepository,
    private val points: TrustPointsRepository,
    private val notifier: GamificationNotifier,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val rules: GameRules = GameRules.PRODUCTION,
) {
    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    /**
     * Cierra, en orden, cada semana vencida (lunes siguiente 00:05) que no esté
     * cerrada, desde la del lanzamiento. Tras una caída se pone al día. Si una
     * semana falla, la excepción corta aquí: la siguiente no se puede cerrar
     * sobre una racha a medio aplicar. Devuelve cuántas semanas cerró.
     */
    fun closeDueWeeks(): Int {
        val since = points.pointsSince() ?: return 0
        val now = now()
        val closed = streaks.closedWeeks()
        var week = SeasonCalendar.weekStartOf(since)
        var count = 0
        while (SeasonCalendar.isCloseDue(week, now)) {
            if (week !in closed) {
                closeWeek(week, since, now)
                count++
            }
            week = week.plusWeeks(1)
        }
        return count
    }

    private fun closeWeek(week: LocalDate, since: LocalDateTime, now: LocalDateTime) {
        streaks.startClosure(week, now)
        val from = SeasonCalendar.weekFrom(week)
        val until = SeasonCalendar.weekUntil(week)
        for (playerId in streaks.playersToEvaluate(week, from, until, since)) {
            // Sin ficha no hay racha (los usuarios sin ficha solo acumulan puntos).
            val state = streaks.streakOf(playerId) ?: continue
            val played = streaks.playedInWeek(playerId, from, until, since)
            val step = StreakRules.next(state, played) ?: continue
            streaks.applyWeek(playerId, week, step, now)
        }
        streaks.finishClosure(week, now)
    }

    /**
     * Viernes de 18:00 a 20:59 ([GameRules.isStreakReminderWindow]): avisa a
     * quien tiene racha y esta semana todavía no juega. Fuera de esa franja no
     * hace nada (si el servidor vuelve después de las 21:00, ese viernes ya no se
     * avisa). Nunca repite el mismo día: la consulta excluye a quien ya tiene un
     * aviso de gamificación hoy. Devuelve cuántos avisos salieron.
     */
    fun sendStreakAtRiskReminders(): Int {
        val now = now()
        if (!rules.isStreakReminderWindow(now)) return 0
        val since = points.pointsSince() ?: return 0
        val week = SeasonCalendar.weekStartOf(now)
        val candidates = streaks.atRiskCandidates(
            from = SeasonCalendar.weekFrom(week),
            until = SeasonCalendar.weekUntil(week),
            since = since,
            today = now.toLocalDate(),
        )
        return candidates.count { c ->
            notifier.trySend(
                userId = c.userId,
                kind = STREAK_AT_RISK,
                text = PushCopy.streakAtRisk(c.currentStreak, hasFreeze = c.freezes > 0),
            )
        }
    }

    companion object {
        /** `type` del push y `kind` de la reserva diaria. */
        const val STREAK_AT_RISK = "streak_at_risk"
    }
}
