package com.eldraft.android.ui.season

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.core.network.userMessage
import com.eldraft.data.models.DevCycleReport
import com.eldraft.data.models.DevQuestsResult
import com.eldraft.data.models.DevWeekReport
import com.eldraft.domain.usecase.devtools.AdvanceWeekUseCase
import com.eldraft.domain.usecase.devtools.RerollQuestsUseCase
import com.eldraft.domain.usecase.devtools.RunGamificationCycleUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Acciones de la tarjeta "Herramientas de prueba". */
enum class DevAction { RUN_CYCLE, ADVANCE_WEEK, REROLL_QUESTS }

/** Lo que devolvió la última acción, para que la pantalla lo cuente. */
sealed interface DevResult {
    data class Cycle(val report: DevCycleReport) : DevResult
    data class Week(val report: DevWeekReport) : DevResult
    data class Quests(val result: DevQuestsResult) : DevResult
}

/**
 * Estado de la tarjeta "Herramientas de prueba" de Tu temporada (solo con el perfil
 * de pruebas del backend).
 *
 * - [running]: la acción en curso; mientras no sea null, todos los botones se
 *   deshabilitan (una sola a la vez: comparten el mutex del ciclo en el backend).
 * - [result] / [error]: el desenlace de la última acción (uno u otro).
 * - [finished]: sube en 1 cada vez que termina una acción, bien o mal. La pantalla
 *   lo usa de llave para avisar del desenlace y, si salió bien, recargar la temporada.
 *
 * Si el backend se reinició sin el perfil, el caso de uso vuelve las reglas a
 * producción (la tarjeta desaparece sola) y el error lo explica.
 */
data class DevToolsUiState(
    val running: DevAction? = null,
    val result: DevResult? = null,
    val error: String? = null,
    val finished: Int = 0,
) {
    val isBusy: Boolean get() = running != null
}

class DevToolsViewModel(
    private val runCycleUseCase: RunGamificationCycleUseCase,
    private val advanceWeekUseCase: AdvanceWeekUseCase,
    private val rerollQuestsUseCase: RerollQuestsUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(DevToolsUiState())
    val state: StateFlow<DevToolsUiState> = _state.asStateFlow()

    /** Corre ya una vuelta del ciclo de gamificación (liquidar, insignias, semanas…). */
    fun runCycle() = perform(DevAction.RUN_CYCLE, "No se pudo correr el ciclo") {
        DevResult.Cycle(runCycleUseCase())
    }

    /** "Pasa" una semana moviendo los datos al pasado. Destructivo: la pantalla confirma antes. */
    fun advanceWeek() = perform(DevAction.ADVANCE_WEEK, "No se pudo pasar la semana") {
        DevResult.Week(advanceWeekUseCase(weeks = 1))
    }

    /**
     * Cambia los retos de la semana: sin [keys] sortea otra combinación válida; con
     * [keys] (uno fácil, uno medio y uno difícil) usa esos.
     */
    fun rerollQuests(keys: List<String>? = null) = perform(DevAction.REROLL_QUESTS, "No se pudieron cambiar los retos") {
        DevResult.Quests(rerollQuestsUseCase(keys = keys))
    }

    private fun perform(action: DevAction, fallback: String, block: suspend () -> DevResult) {
        if (_state.value.isBusy) return
        _state.update { it.copy(running = action, error = null) }
        viewModelScope.launch {
            try {
                val result = block()
                _state.update { it.copy(running = null, result = result, error = null, finished = it.finished + 1) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(running = null, result = null, error = e.userMessage(fallback), finished = it.finished + 1)
                }
            }
        }
    }
}
