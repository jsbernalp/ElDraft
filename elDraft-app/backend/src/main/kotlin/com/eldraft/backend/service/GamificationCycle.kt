package com.eldraft.backend.service

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Los pasos de una vuelta del ciclo de gamificación, en el orden en que corren.
 * El orden importa: primero se liquidan los puntos de los partidos cuya ventana
 * del QR cerró y enseguida se evalúan sus insignias y retos; luego el
 * compañerismo y sus insignias y retos (Compañero de oro, reto de
 * Deportividad); después el cierre semanal de la racha y al final el aviso de
 * "racha en peligro" (que comparte con las insignias el tope de un aviso por día).
 *
 * [key] viaja al cliente en `failures` de `/dev/gamification/run`; [label] es el
 * nombre que sale en los logs del Scheduler (el de siempre).
 */
enum class GamificationStep(val key: String, val label: String) {
    POINTS("points", "liquidación de puntos"),
    BADGES("badges", "insignias y retos"),
    SPORTSMANSHIP("sportsmanship", "reparto de compañerismo"),
    SPORTSMANSHIP_BADGES("sportsmanship_badges", "insignias y retos de compañerismo"),
    WEEKS("weeks", "cierre semanal de racha"),
    STREAK_REMINDERS("streak_reminders", "aviso de racha en peligro"),
}

/** Un paso que lanzó: cuál y con qué mensaje (el de la excepción, tal cual). */
data class CycleFailure(val step: GamificationStep, val message: String?)

/**
 * Lo que hizo una vuelta del ciclo. [counts] trae un valor por paso, en el orden
 * de [GamificationStep] (0 si falló); [failures], los pasos que lanzaron.
 */
data class CycleReport(
    val counts: Map<GamificationStep, Int>,
    val failures: List<CycleFailure>,
) {
    fun count(step: GamificationStep): Int = counts[step] ?: 0
}

/**
 * Una vuelta completa del ciclo de gamificación (capas 3a y 3b). La corren el
 * Scheduler (cada `gamification.tickSeconds`) y, con el perfil de pruebas,
 * `POST /dev/gamification/run`. Cada paso es idempotente y tiene su propio
 * try/catch: que uno falle no frena a los demás, y la próxima vuelta lo retoma.
 *
 * Es dueño de un [Mutex]: dos vueltas nunca corren a la vez en este proceso, y
 * "pasar semana" mueve los datos con el mutex tomado ([exclusiveThenRun]), así
 * que el ciclo nunca ve un cambio a medias.
 *
 * Asume una sola réplica del backend (numReplicas 1): con dos, ambas correrían
 * el mismo ciclo. La idempotencia evita duplicados, pero no el trabajo doble.
 */
class GamificationCycle(private val runners: Map<GamificationStep, () -> Int>) {

    constructor(trustPoints: TrustPointsService, badges: BadgeService, streaks: StreakService) : this(
        mapOf(
            GamificationStep.POINTS to trustPoints::settleDueMatches,
            GamificationStep.BADGES to badges::evaluateDue,
            GamificationStep.SPORTSMANSHIP to trustPoints::settleDueSportsmanship,
            GamificationStep.SPORTSMANSHIP_BADGES to badges::evaluateDueSportsmanship,
            GamificationStep.WEEKS to streaks::closeDueWeeks,
            GamificationStep.STREAK_REMINDERS to streaks::sendStreakAtRiskReminders,
        ),
    )

    init {
        require(runners.keys == GamificationStep.entries.toSet()) {
            "El ciclo necesita los ${GamificationStep.entries.size} pasos; faltan ${GamificationStep.entries - runners.keys}"
        }
    }

    private val mutex = Mutex()

    /** Corre una vuelta completa con el mutex tomado. Bloquea en JDBC: llámalo desde Dispatchers.IO. */
    suspend fun runOnce(): CycleReport = mutex.withLock { runSteps() }

    /**
     * Corre [block] y enseguida una vuelta del ciclo, todo con el mutex tomado:
     * ni el Scheduler ni otra llamada pueden colarse en medio.
     */
    suspend fun <T> exclusiveThenRun(block: () -> T): Pair<T, CycleReport> = mutex.withLock {
        val result = block()
        result to runSteps()
    }

    private fun runSteps(): CycleReport {
        val counts = linkedMapOf<GamificationStep, Int>()
        val failures = mutableListOf<CycleFailure>()
        for (step in GamificationStep.entries) {
            counts[step] = try {
                runners.getValue(step)()
            } catch (e: Exception) {
                failures += CycleFailure(step, e.message)
                0
            }
        }
        return CycleReport(counts, failures)
    }
}
