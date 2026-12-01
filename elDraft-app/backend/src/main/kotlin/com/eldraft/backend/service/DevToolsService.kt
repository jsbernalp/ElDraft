package com.eldraft.backend.service

import com.eldraft.backend.repository.DevToolsRepository
import com.eldraft.backend.repository.QuestAssignment
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.random.Random

/** Resultado de "pasar semana": cuántas, el lunes de la semana en curso, filas movidas y la vuelta del ciclo. */
data class WeekAdvanceResult(
    val weeks: Int,
    val currentWeekStart: LocalDate,
    val shiftedRows: Int,
    val cycle: CycleReport,
)

/** Los retos de [playerId] en la semana [weekStart] tras reemplazarlos. */
data class DevQuestsResult(val playerId: UUID, val weekStart: LocalDate, val quests: List<QuestView>)

/**
 * Herramientas del perfil de pruebas (`/api/v1/dev/...`, que solo se montan con
 * [RulesProfile.TESTING]): correr el ciclo ya, pasar semanas, cambiar los retos
 * y registrar una llegada sin QR. Validan con [IllegalArgumentException] (400)
 * o con las excepciones de asistencia de siempre, así que StatusPages no cambia.
 *
 * "Pasar semana" no simula el reloj: mueve los datos hacia el pasado, que para
 * todas las reglas equivale a "pasó una semana". Ver [DevToolsRepository.shiftWeeks].
 */
class DevToolsService(
    private val cycle: GamificationCycle,
    private val repo: DevToolsRepository,
    private val quests: QuestService,
    private val attendance: AttendanceService,
    private val rules: GameRules,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val random: Random = Random.Default,
) {
    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    /**
     * Segunda barrera, además de montar las rutas dev solo con el perfil: si un
     * refactor llegara a exponer estas rutas en producción, cada herramienta
     * se niega igual antes de tocar datos ("pasar semana" es destructivo).
     */
    private fun requireTesting() =
        check(rules.isTesting) { "Las herramientas de pruebas solo existen con el perfil de pruebas" }

    /** Una vuelta completa del ciclo de gamificación, ya. */
    suspend fun runCycle(): CycleReport {
        requireTesting()
        return cycle.runOnce()
    }

    /**
     * Mueve [weeks] semanas hacia el pasado todos los datos con fecha y corre el
     * ciclo, todo con el mutex del ciclo tomado. La semana con la actividad
     * queda en W−1 con su cierre vencido, y el ciclo la cierra.
     */
    suspend fun advanceWeeks(weeks: Int): WeekAdvanceResult {
        requireTesting()
        require(weeks in 1..DevToolsRepository.MAX_WEEKS) {
            "weeks debe estar entre 1 y ${DevToolsRepository.MAX_WEEKS}"
        }
        val (shifted, report) = cycle.exclusiveThenRun { repo.shiftWeeks(weeks) }
        return WeekAdvanceResult(
            weeks = weeks,
            currentWeekStart = SeasonCalendar.weekStartOf(now()),
            shiftedRows = shifted,
            cycle = report,
        )
    }

    /**
     * Reemplaza los 3 retos de la semana en curso de [playerId] (por defecto,
     * [callerId]). Con [keys], deben ser uno por nivel, de familias distintas y
     * del catálogo; sin ellas, se sortea un juego válido distinto del actual.
     */
    fun replaceQuests(callerId: UUID, playerId: UUID?, keys: List<String>?): DevQuestsResult {
        requireTesting()
        val target = playerId ?: callerId
        val chosen = keys?.let(::parseQuestSet)
        require(target == callerId || repo.userExists(target)) { "No existe un usuario con ese playerId" }

        val now = now()
        val week = SeasonCalendar.weekStartOf(now)
        val set = chosen ?: run {
            val current = quests.questsFor(target, week).mapNotNull { QuestKey.fromKey(it.key) }
            QuestRules.randomValidSet(exclude = current, random = random)
        }
        val ordered = set.sortedBy { it.tier.ordinal }
        repo.replaceQuests(
            playerId = target,
            weekStart = week,
            quests = ordered.map {
                QuestAssignment(slot = it.tier.key, questKey = it.key, goal = it.goal, points = QuestRules.points(it.tier))
            },
            now = now,
        )
        return DevQuestsResult(target, week, quests.questsFor(target, week))
    }

    /**
     * Registra la llegada de [playerId] (por defecto, [callerId]) sin QR, con las
     * mismas reglas que el escaneo menos el token: participante, dentro de la
     * ventana del partido, sin asistencia previa.
     */
    fun registerArrival(callerId: UUID, convocatoryId: UUID, playerId: UUID?): ScanResult {
        requireTesting()
        return attendance.registerWithoutQr(convocatoryId, playerId ?: callerId)
    }

    /** Las claves pedidas, validadas: del catálogo, uno por nivel y de familias distintas. */
    private fun parseQuestSet(keys: List<String>): List<QuestKey> {
        val parsed = keys.map { raw ->
            QuestKey.fromKey(raw.trim()) ?: throw IllegalArgumentException(
                "Reto desconocido '$raw'. Usa: ${QuestKey.entries.joinToString { it.key }}",
            )
        }
        require(QuestRules.validSet(parsed)) {
            "Elige 3 retos: uno fácil, uno medio y uno difícil, de familias distintas"
        }
        return parsed
    }
}
