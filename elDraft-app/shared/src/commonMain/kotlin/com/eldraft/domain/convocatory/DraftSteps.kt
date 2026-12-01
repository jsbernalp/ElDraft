package com.eldraft.domain.convocatory

import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.GameRules
import kotlinx.datetime.LocalDateTime

/** Máximo de cupos que acepta una convocatoria. */
const val MAX_SLOTS = 30

/** Pasos del wizard de crear convocatoria (DETAILS: fecha, hora, ambiente, cuota y equipo), en orden. */
enum class DraftStep {
    LINEUP, LOCATION, DETAILS, REVIEW;

    /** Posición 1-based, para "Paso N de [total]". */
    val number: Int get() = ordinal + 1

    /** Siguiente paso, o null en el último. */
    fun next(): DraftStep? = entries.getOrNull(ordinal + 1)

    /** Paso anterior, o null en el primero. */
    fun previous(): DraftStep? = entries.getOrNull(ordinal - 1)

    companion object {
        val total: Int get() = entries.size
    }
}

/**
 * Lo mínimo del formulario que decide si un paso es válido. [rules] decide la
 * anticipación mínima; por defecto, las vigentes al construirlo (Android pasa
 * las de `LocalGameRules` para recomponer cuando cambian).
 */
data class DraftInput(
    val slotCount: Int = 0,
    val hasPositions: Boolean = false,
    val hasLocation: Boolean = false,
    val scheduledAt: LocalDateTime,
    val now: LocalDateTime,
    val ambiente: String = "",
    val teamEnabled: Boolean = false,
    val selectedTeamId: String? = null,
    val teamWindow: Int? = null,
    val rules: GameRules = ActiveGameRules.current,
) {
    val scheduledAtValid: Boolean get() = isSchedulable(scheduledAt, now, rules)
    val ambienteReady: Boolean get() = ambiente.isNotBlank()
    val teamReady: Boolean get() = !teamEnabled || (selectedTeamId != null && teamWindow != null)
}

/** Equipo que realmente cuenta en el formulario: [active] y, si hay, su [teamId] válido. */
data class TeamSelection(val active: Boolean, val teamId: String?)

/**
 * Lo de equipo solo cuenta si la sección existe: si la lista de equipos está vacía
 * (p. ej. falló la carga) un equipo "activado" no cuenta, para no bloquear DETAILS
 * sin forma de corregirlo. Un id guardado que ya no está en la lista se trata como
 * no elegido.
 */
fun resolveTeamSelection(
    teamEnabled: Boolean,
    availableTeamIds: List<String>,
    selectedTeamId: String?,
): TeamSelection = TeamSelection(
    active = teamEnabled && availableTeamIds.isNotEmpty(),
    teamId = selectedTeamId?.takeIf { it in availableTeamIds },
)

/** True si los datos de [step] son válidos (REVIEW: todo lo anterior lo es). */
fun isComplete(step: DraftStep, input: DraftInput): Boolean = when (step) {
    DraftStep.LINEUP -> input.hasPositions && input.slotCount in 1..MAX_SLOTS
    DraftStep.LOCATION -> input.hasLocation
    DraftStep.DETAILS -> input.scheduledAtValid && input.ambienteReady && input.teamReady
    DraftStep.REVIEW -> DraftStep.entries.filter { it != DraftStep.REVIEW }.all { isComplete(it, input) }
}

/** Se puede pasar al siguiente paso (en REVIEW equivale a poder publicar). */
fun canAdvance(step: DraftStep, input: DraftInput): Boolean = isComplete(step, input)

/** Se puede publicar: todos los pasos anteriores a REVIEW están completos. */
fun canPublish(input: DraftInput): Boolean = isComplete(DraftStep.REVIEW, input)
