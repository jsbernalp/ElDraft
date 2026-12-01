package com.eldraft.domain.usecase.devtools

import com.eldraft.core.network.ApiException
import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.DevCycleReport
import com.eldraft.data.models.DevQuestsResult
import com.eldraft.data.models.DevWeekReport
import com.eldraft.domain.repository.DevToolsRepository
import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.season.QuestKey
import com.eldraft.domain.season.QuestTier

/** Semanas que acepta "Pasar semanas" (igual que el backend). */
val DEV_WEEKS_RANGE: IntRange = 1..8

/**
 * El backend ya no tiene el perfil de pruebas (se reinició sin `-PtestProfile`):
 * `/api/v1/dev/…` respondió 404 sin cuerpo. Las reglas vigentes vuelven a
 * producción antes de lanzarla, así la franja y la tarjeta de pruebas se ocultan.
 * Su `message` es apto para mostrar (`userMessage` lo devuelve tal cual).
 */
class TestingProfileOffException : RuntimeException(
    "El backend ya no está en perfil de pruebas. Reinícialo con -PtestProfile.",
)

/**
 * Corre [block] traduciendo el 404 de ruta inexistente (sin `code` en el cuerpo)
 * a [TestingProfileOffException]. Un 404 del backend con código (p. ej.
 * `NOT_FOUND` "Convocatoria no encontrada") es un error real y sigue tal cual.
 */
private suspend fun <T> devCall(block: suspend () -> T): T = try {
    block()
} catch (e: ApiException) {
    if (e.status == 404 && e.code == null) {
        ActiveGameRules.reset()
        throw TestingProfileOffException()
    }
    throw e
}

/** "Correr el ciclo ahora": una vuelta completa del ciclo de gamificación. */
class RunGamificationCycleUseCase(
    private val repository: DevToolsRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(): DevCycleReport = devCall { repository.runCycle() }
}

/**
 * "Pasar N semanas" (por defecto 1). DESTRUCTIVO: mueve al pasado todas las
 * fechas de la BD local; un partido futuro o en curso queda jugado. Conviene
 * confirmarlo en la UI. [weeks] debe estar en [DEV_WEEKS_RANGE].
 */
class AdvanceWeekUseCase(
    private val repository: DevToolsRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(weeks: Int = 1): DevWeekReport {
        require(weeks in DEV_WEEKS_RANGE) { "weeks debe estar entre 1 y 8" }
        return devCall { repository.advanceWeeks(weeks) }
    }
}

/**
 * "Cambiar mis retos". Sin [keys] el backend sortea un juego válido distinto del
 * actual (lo que usa el botón). Con [keys], deben ser 3 claves conocidas: una
 * fácil, una media y una difícil, de familias distintas (falla sin llamar al
 * backend si no). [playerId] null = quien llama.
 */
class RerollQuestsUseCase(
    private val repository: DevToolsRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(playerId: String? = null, keys: List<String>? = null): DevQuestsResult {
        val cleanKeys = keys?.map { it.trim() }
        if (cleanKeys != null) {
            val unknown = cleanKeys.firstOrNull { QuestKey.fromKey(it) == QuestKey.UNKNOWN }
            require(unknown == null) { "Reto desconocido '$unknown'" }
            val quests = cleanKeys.map { QuestKey.fromKey(it) }
            val validSet = quests.size == 3 &&
                quests.map { it.tier }.toSet() == setOf(QuestTier.EASY, QuestTier.MEDIUM, QuestTier.HARD) &&
                quests.map { it.family }.distinct().size == 3
            require(validSet) { "Elige 3 retos: uno fácil, uno medio y uno difícil, de familias distintas" }
        }
        val cleanPlayer = playerId?.trim()?.takeIf { it.isNotEmpty() }
        return devCall { repository.replaceQuests(cleanPlayer, cleanKeys) }
    }
}

/**
 * Registra la llegada sin QR (respaldo con un solo emulador), con las mismas
 * reglas y errores que el escaneo: participante, dentro de la ventana, sin
 * asistencia previa. [playerId] null = quien llama.
 */
class RegisterArrivalWithoutQrUseCase(
    private val repository: DevToolsRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(convocatoryId: String, playerId: String? = null): AttendanceScanResult {
        val id = convocatoryId.trim()
        require(id.isNotEmpty()) { "Falta el partido" }
        val cleanPlayer = playerId?.trim()?.takeIf { it.isNotEmpty() }
        return devCall { repository.registerArrival(id, cleanPlayer) }
    }
}
