package com.eldraft.backend.plugins

import com.eldraft.backend.service.BadgeService
import com.eldraft.backend.service.ConvocatoryService
import com.eldraft.backend.service.StreakService
import com.eldraft.backend.service.TeamPriorityService
import com.eldraft.backend.service.TrustPointsService
import io.ktor.server.application.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.ktor.ext.get
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Tareas periódicas en segundo plano (recordatorios de convocatorias sin
 * postulantes). Vive dentro del backend Ktor: arranca al iniciar la aplicación
 * y se detiene con ella (usa el scope de la aplicación, que se cancela en el
 * shutdown). El intervalo se lee de `notifications.reminderIntervalMinutes`;
 * un valor <= 0 deshabilita el recordatorio.
 */
fun Application.configureScheduler() {
    configureTeamWindowScheduler()
    configureReminderScheduler()
    configureGamificationScheduler()
}

/**
 * Gamificación (capas 3a y 3b), una vuelta cada `gamification.tickSeconds` (60
 * por defecto; <= 0 la apaga). El orden importa: primero se liquidan los puntos
 * de los partidos cuya ventana del QR cerró y enseguida se evalúan sus insignias
 * y retos; luego el compañerismo de 24 h y sus insignias y retos (Compañero de
 * oro, reto de Deportividad); después el cierre semanal de la racha y al final
 * el aviso de "racha en peligro" (que comparte con las insignias el tope de un
 * aviso por día). Cada paso es idempotente y tiene su propio try/catch: que uno
 * falle no frena a los demás, y la próxima vuelta lo retoma.
 *
 * Asume una sola réplica del backend (numReplicas 1): con dos, ambas correrían
 * el mismo ciclo. La idempotencia evita duplicados, pero no el trabajo doble.
 */
private fun Application.configureGamificationScheduler() {
    val seconds = environment.config
        .propertyOrNull("gamification.tickSeconds")
        ?.getString()?.toLongOrNull() ?: 60L
    if (seconds <= 0L) {
        log.info("Gamificación DESHABILITADA (tickSeconds=$seconds).")
        return
    }
    val trustPoints = get<TrustPointsService>()
    val streaks = get<StreakService>()
    val badges = get<BadgeService>()
    log.info("Gamificación HABILITADA: cada $seconds s.")
    launch(Dispatchers.IO) {
        while (isActive) {
            delay(seconds.seconds)
            gamificationStep("liquidación de puntos") { trustPoints.settleDueMatches() }
            gamificationStep("insignias y retos") { badges.evaluateDue() }
            gamificationStep("reparto de compañerismo") { trustPoints.settleDueSportsmanship() }
            gamificationStep("insignias y retos de compañerismo") { badges.evaluateDueSportsmanship() }
            gamificationStep("cierre semanal de racha") { streaks.closeDueWeeks() }
            gamificationStep("aviso de racha en peligro") { streaks.sendStreakAtRiskReminders() }
        }
    }
}

private inline fun Application.gamificationStep(name: String, block: () -> Int) {
    try {
        val n = block()
        if (n > 0) log.info("Gamificación, $name: $n.")
    } catch (e: Exception) {
        log.warn("Fallo en la gamificación ($name): ${e.message}")
    }
}

/**
 * Abre las convocatorias con prioridad de equipo cuya ventana ya venció. Corre
 * aparte del recordatorio (cada 30 min) porque las ventanas duran desde 30 min.
 * `teams.windowCheckSeconds` <= 0 lo deshabilita. La apertura también se evalúa al
 * leer, así que un retraso aquí no deja la card desfasada.
 */
private fun Application.configureTeamWindowScheduler() {
    val seconds = environment.config
        .propertyOrNull("teams.windowCheckSeconds")
        ?.getString()?.toLongOrNull() ?: 60L
    if (seconds <= 0L) {
        log.info("Revisión de ventanas de equipo DESHABILITADA (windowCheckSeconds=$seconds).")
        return
    }
    val teamPriority = get<TeamPriorityService>()
    log.info("Revisión de ventanas de equipo HABILITADA: cada $seconds s.")
    launch(Dispatchers.IO) {
        while (isActive) {
            delay(seconds.seconds)
            try {
                teamPriority.openDue()
            } catch (e: Exception) {
                log.warn("Fallo en la revisión de ventanas de equipo: ${e.message}")
            }
        }
    }
}

private fun Application.configureReminderScheduler() {
    val intervalMinutes = environment.config
        .propertyOrNull("notifications.reminderIntervalMinutes")
        ?.getString()?.toLongOrNull() ?: 0L

    if (intervalMinutes <= 0L) {
        log.info("Recordatorio de convocatorias DESHABILITADO (reminderIntervalMinutes=$intervalMinutes).")
        return
    }

    val convocatoryService = get<ConvocatoryService>()
    log.info("Recordatorio de convocatorias HABILITADO: cada $intervalMinutes min.")

    // Atamos la corrutina al ciclo de vida de la aplicación: se cancela sola en
    // el shutdown. Cada vuelta es best-effort y nunca propaga excepciones.
    launch(Dispatchers.IO) {
        // Pequeño respiro inicial para no chocar con el arranque (BD, etc.).
        delay(intervalMinutes.minutes)
        while (isActive) {
            try {
                convocatoryService.sendRemindersForPendingConvocatories()
            } catch (e: Exception) {
                log.warn("Fallo en el ciclo de recordatorios: ${e.message}")
            }
            delay(intervalMinutes.minutes)
        }
    }
}
