package com.eldraft.backend.plugins

import com.eldraft.backend.service.ConvocatoryService
import com.eldraft.backend.service.GameRules
import com.eldraft.backend.service.GamificationCycle
import com.eldraft.backend.service.TeamPriorityService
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
 * Gamificación (capas 3a y 3b), una vuelta de [GamificationCycle] cada
 * `gamification.tickSeconds` (60 por defecto; <= 0 la apaga). El orden de los
 * pasos y el aislamiento de sus fallos viven en el ciclo; aquí solo se marca el
 * ritmo y se registra lo que hizo cada paso.
 *
 * Con el perfil de pruebas el ritmo es [GameRules.schedulerTickSeconds] (si la
 * configuración no lo apagó con <= 0).
 */
private fun Application.configureGamificationScheduler() {
    val seconds = tickSeconds("gamification.tickSeconds")
    if (seconds <= 0L) {
        log.info("Gamificación DESHABILITADA (tickSeconds=$seconds).")
        return
    }
    val cycle = get<GamificationCycle>()
    log.info("Gamificación HABILITADA: cada $seconds s.")
    launch(Dispatchers.IO) {
        while (isActive) {
            delay(seconds.seconds)
            val report = cycle.runOnce()
            val failed = report.failures.associateBy { it.step }
            report.counts.forEach { (step, n) ->
                val failure = failed[step]
                if (failure != null) {
                    log.warn("Fallo en la gamificación (${step.label}): ${failure.message}")
                } else if (n > 0) {
                    log.info("Gamificación, ${step.label}: $n.")
                }
            }
        }
    }
}

/**
 * El ritmo de una tarea periódica: lo configurado en [path] (60 s por defecto;
 * <= 0 la apaga), o el del perfil de reglas si lo fija y la tarea no está apagada.
 */
private fun Application.tickSeconds(path: String): Long {
    val configured = environment.config.propertyOrNull(path)?.getString()?.toLongOrNull() ?: 60L
    if (configured <= 0L) return configured
    return get<GameRules>().schedulerTickSeconds ?: configured
}

/**
 * Abre las convocatorias con prioridad de equipo cuya ventana ya venció. Corre
 * aparte del recordatorio (cada 30 min) porque las ventanas duran desde 30 min.
 * `teams.windowCheckSeconds` <= 0 lo deshabilita. La apertura también se evalúa al
 * leer, así que un retraso aquí no deja la card desfasada. Con el perfil de
 * pruebas va al ritmo de [GameRules.schedulerTickSeconds].
 */
private fun Application.configureTeamWindowScheduler() {
    val seconds = tickSeconds("teams.windowCheckSeconds")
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
