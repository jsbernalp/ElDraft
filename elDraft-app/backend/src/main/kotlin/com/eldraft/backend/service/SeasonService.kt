package com.eldraft.backend.service

import com.eldraft.backend.repository.PointLineRecord
import com.eldraft.backend.repository.StreakRepository
import com.eldraft.backend.repository.TrustPointsRepository
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/** Cómo se pinta una semana en la franja de "Tu temporada"; [key] viaja al cliente. */
enum class WeekMark(val key: String) {
    /** La semana en curso (el cliente la pinta con `thisWeekPlayed`). */
    CURRENT("current"),
    PLAYED("played"),
    /** No jugó y el comodín salvó la racha. */
    FROZEN("frozen"),
    MISSED("missed"),
    /** Anterior al lanzamiento de la temporada. */
    NONE("none"),
}

/**
 * Racha para mostrar. [current] son las semanas seguidas YA CERRADAS: la semana
 * en curso no suma hasta el cierre del lunes (el cliente decide cómo mostrarla
 * con [thisWeekPlayed]). Si una semana pasada todavía no se cierra (el lunes
 * entre las 00:00 y las 00:05, o más si el cierre se atrasa), [current], [best]
 * y [freezes] ya reflejan lo que ese cierre va a dejar.
 */
data class SeasonStreakView(
    val current: Int,
    val best: Int,
    val freezes: Int,
    val maxFreezes: Int,
    val weeksPerFreeze: Int,
    val thisWeekPlayed: Boolean,
)

data class SeasonWeekView(val weekStart: LocalDate, val isoWeek: Int, val mark: WeekMark)

data class SeasonView(
    val totalPoints: Int,
    val weekPoints: Int,
    /** Lo "en juego": partidos escaneados que aún no se liquidan. */
    val pendingPoints: Int,
    val today: LocalDate,
    val weekStart: LocalDate,
    val weekEnd: LocalDate,
    val isoWeek: Int,
    val streak: SeasonStreakView,
    /** [WEEKS_SHOWN] semanas, la actual al final. */
    val weeks: List<SeasonWeekView>,
    val recentPoints: List<PointLineRecord>,
    /** Retos de la semana en curso (capa 3b): fácil, media, difícil. */
    val quests: List<QuestView>,
    val badges: SeasonBadges,
    /** Tarjetas activas (capa 3c); null si falló la consulta. */
    val discipline: DisciplineView? = null,
    /** Liga del barrio (capa 3d); null si falló la consulta. */
    val league: SeasonLeague? = null,
)

/** Las tarjetas activas (sin limpiar ni revocar) de quien llama, la más antigua primero. */
data class DisciplineView(val cards: List<CardStanding>)

/**
 * Lo que el resumen del partido añade de la temporada. [badges] (capa 3b) es
 * null si no aplica o si falló: las insignias nunca tumban puntos ni racha.
 */
data class MatchSummaryExtras(
    val points: MatchPointsView?,
    val streak: SeasonStreakView?,
    val badges: MatchBadgesView? = null,
)

/**
 * "Tu temporada" (GET /me/season) y la parte de temporada del resumen del
 * partido. Solo lee: lo que cambia puntos y racha vive en [TrustPointsService]
 * y [StreakService]; insignias y retos, en [BadgeService] y [QuestService].
 */
class SeasonService(
    private val points: TrustPointsRepository,
    private val streaks: StreakRepository,
    private val trustPoints: TrustPointsService,
    private val quests: QuestService,
    private val badges: BadgeService,
    private val cards: CardService,
    private val league: LeagueService,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private val log = LoggerFactory.getLogger(SeasonService::class.java)

    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    fun season(userId: UUID): SeasonView {
        val now = now()
        val today = now.toLocalDate()
        val week = SeasonCalendar.weekStartOf(today)
        val since = points.pointsSince()
        val totals = points.totals(userId, week)
        val pending = since?.let { s ->
            points.pendingScans(userId, s).sumOf { scan ->
                TrustPointsRules.baseLines(scan.organizerId == userId, scan.scannedAt, scan.scheduledAt)
                    .sumOf { it.second }
            }
        } ?: 0
        val stored = streaks.streakOf(userId)
        val projection = stored?.let { project(userId, it, week, since) }
        // Sin ficha: racha en cero y el comodín inicial (no se evalúa, pero se ve).
        val state = projection?.state ?: StreakState(0, 0, StreakRules.INITIAL_FREEZES)
        return SeasonView(
            totalPoints = totals.total,
            weekPoints = totals.week,
            pendingPoints = pending,
            today = today,
            weekStart = week,
            weekEnd = SeasonCalendar.weekEndOf(week),
            isoWeek = SeasonCalendar.isoWeek(week),
            streak = streakView(userId, state, week, since),
            weeks = weeks(userId, week, since, projection?.outcomes.orEmpty()),
            recentPoints = points.recentLines(userId, RECENT_POINTS),
            quests = seasonQuests(userId, week),
            badges = seasonBadges(userId),
            discipline = seasonDiscipline(userId),
            league = seasonLeague(userId),
        )
    }

    /**
     * Retos e insignias van aislados: si fallan, la temporada sale igual con
     * puntos y racha, sin retos y con el catálogo en cero. El contrato no cambia
     * (los campos siempre viajan).
     */
    private fun seasonQuests(userId: UUID, week: LocalDate): List<QuestView> = try {
        quests.questsFor(userId, week)
    } catch (e: Exception) {
        log.warn("Temporada sin retos para $userId: ${e.message}")
        emptyList()
    }

    private fun seasonBadges(userId: UUID): SeasonBadges = try {
        badges.seasonBadges(userId)
    } catch (e: Exception) {
        log.warn("Temporada sin insignias para $userId: ${e.message}")
        SeasonBadges(earned = 0, total = BadgeKey.entries.size, unseen = emptyList())
    }

    /** Las tarjetas tampoco tumban la temporada: si fallan, `discipline` sale null. */
    private fun seasonDiscipline(userId: UUID): DisciplineView? = try {
        DisciplineView(cards.active(userId))
    } catch (e: Exception) {
        log.warn("Temporada sin tarjetas para $userId: ${e.message}")
        null
    }

    /** La liga tampoco tumba la temporada: si falla, `league` sale null. */
    private fun seasonLeague(userId: UUID): SeasonLeague? = try {
        league.summary(userId)
    } catch (e: Exception) {
        log.warn("Temporada sin liga para $userId: ${e.message}")
        null
    }

    /**
     * Puntos del partido, racha e insignias para el resumen. Se llama DESPUÉS de
     * [AttendanceService.summary], que ya validó al participante. La racha es
     * null para quien no tiene ficha de jugador. Las insignias van aparte: si
     * fallan, salen null y el resto del resumen sale igual.
     */
    fun summaryExtras(convocatoryId: UUID, userId: UUID): MatchSummaryExtras {
        val streak = streaks.streakOf(userId)?.let { stored ->
            val week = SeasonCalendar.weekStartOf(now())
            val since = points.pointsSince()
            streakView(userId, project(userId, stored, week, since).state, week, since)
        }
        val matchBadges = try {
            badges.matchBadges(convocatoryId, userId)
        } catch (e: Exception) {
            log.warn("Resumen sin insignias para $convocatoryId: ${e.message}")
            null
        }
        return MatchSummaryExtras(
            points = trustPoints.matchPoints(convocatoryId, userId),
            streak = streak,
            badges = matchBadges,
        )
    }

    /** La racha con los cierres pendientes ya aplicados (sin escribir nada) y qué dejó cada uno. */
    private data class Projection(val state: StreakState, val outcomes: Map<LocalDate, StreakOutcome?>)

    /**
     * Aplica en memoria, con [StreakRules] y en orden, los cierres que todavía no
     * corrieron para este jugador: semanas desde la del lanzamiento y anteriores a
     * [currentWeek] cuyo cierre no terminó y sin fila suya en `streak_weeks`.
     * Mismas consultas y misma regla que [StreakService.closeDueWeeks], así que
     * cuando el cierre corre de verdad el resultado coincide y no se cuenta dos
     * veces (la semana ya tiene fila o está cerrada y deja de proyectarse).
     *
     * Solo para quien tiene ficha: el cierre no evalúa a nadie más. Sin
     * lanzamiento no hay nada que proyectar.
     */
    private fun project(userId: UUID, stored: StreakState, currentWeek: LocalDate, since: LocalDateTime?): Projection {
        if (since == null) return Projection(stored, emptyMap())
        val closed = streaks.closedWeeks()
        var applied: Set<LocalDate>? = null
        var state = stored
        val outcomes = linkedMapOf<LocalDate, StreakOutcome?>()
        var week = SeasonCalendar.weekStartOf(since)
        while (week.isBefore(currentWeek)) {
            if (week !in closed) {
                // Se consulta solo si hay alguna semana pendiente (casi nunca).
                val done = applied ?: streaks.recentWeeks(userId, week).map { it.weekStart }.toSet().also { applied = it }
                if (week !in done) {
                    val played = streaks.playedInWeek(userId, SeasonCalendar.weekFrom(week), SeasonCalendar.weekUntil(week), since)
                    val step = StreakRules.next(state, played)
                    state = step?.after ?: state
                    outcomes[week] = step?.outcome
                }
            }
            week = week.plusWeeks(1)
        }
        return Projection(state, outcomes)
    }

    private fun streakView(userId: UUID, state: StreakState, week: LocalDate, since: LocalDateTime?) =
        SeasonStreakView(
            current = state.current,
            best = state.best,
            freezes = state.freezes,
            maxFreezes = StreakRules.MAX_FREEZES,
            weeksPerFreeze = StreakRules.WEEKS_PER_FREEZE,
            thisWeekPlayed = since != null && streaks.playedInWeek(
                userId,
                SeasonCalendar.weekFrom(week),
                SeasonCalendar.weekUntil(week),
                since,
            ),
        )

    /**
     * La franja de [WEEKS_SHOWN] semanas. Una semana pasada sin fila en
     * `streak_weeks` usa el cierre proyectado ([projected], misma regla que la
     * racha mostrada) y, si no lo hay (racha en 0 y no jugó, o usuario sin ficha),
     * la asistencia de esa semana.
     */
    private fun weeks(
        userId: UUID,
        currentWeek: LocalDate,
        since: LocalDateTime?,
        projected: Map<LocalDate, StreakOutcome?>,
    ): List<SeasonWeekView> {
        val first = currentWeek.minusWeeks((WEEKS_SHOWN - 1).toLong())
        val launchWeek = since?.let { SeasonCalendar.weekStartOf(it) }
        val rows = streaks.recentWeeks(userId, first).associateBy { it.weekStart }
        return (0 until WEEKS_SHOWN).map { i ->
            val week = first.plusWeeks(i.toLong())
            val mark = when {
                week == currentWeek -> WeekMark.CURRENT
                since == null || launchWeek == null || week.isBefore(launchWeek) -> WeekMark.NONE
                rows[week] != null -> markOf(StreakOutcome.fromKey(rows[week]!!.outcome))
                week in projected -> markOf(projected[week])
                streaks.playedInWeek(userId, SeasonCalendar.weekFrom(week), SeasonCalendar.weekUntil(week), since) ->
                    WeekMark.PLAYED
                else -> WeekMark.MISSED
            }
            SeasonWeekView(weekStart = week, isoWeek = SeasonCalendar.isoWeek(week), mark = mark)
        }
    }

    /** played → jugada, frozen → congelada, broken o sin cambio (racha 0 sin jugar) → perdida. */
    private fun markOf(outcome: StreakOutcome?): WeekMark = when (outcome) {
        StreakOutcome.PLAYED -> WeekMark.PLAYED
        StreakOutcome.FROZEN -> WeekMark.FROZEN
        StreakOutcome.BROKEN, null -> WeekMark.MISSED
    }

    companion object {
        const val WEEKS_SHOWN = 8
        const val RECENT_POINTS = 20
    }
}
