package com.eldraft.android.ui.postulation

import com.eldraft.core.network.userMessage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.android.notifications.NotificationRefreshBus
import com.eldraft.android.notifications.RefreshEvent
import com.eldraft.data.models.MyPostulation
import com.eldraft.domain.usecase.postulation.GetMyPostulationsUseCase
import com.eldraft.domain.usecase.postulation.WithdrawPostulationUseCase
import com.eldraft.domain.match.nextMatchListRefresh
import com.eldraft.domain.rules.ActiveGameRules
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock

/** Estado de "mis partidos como jugador" (postulaciones propias). */
data class MyPostulationsUiState(
    val postulations: List<MyPostulation> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val withdrawingId: String? = null,
    /**
     * Fallo al retirar. Va aparte de [error] porque se muestra DENTRO del diálogo
     * de confirmación (que se dibuja en su propia ventana y taparía un snackbar),
     * mientras que [error] es de la carga de la lista y sí va al snackbar.
     */
    val withdrawError: String? = null,
    val withdrawSuccess: Boolean = false,
)

class MyPostulationsViewModel(
    private val getMyPostulations: GetMyPostulationsUseCase,
    private val withdrawPostulation: WithdrawPostulationUseCase,
    private val refreshBus: NotificationRefreshBus,
) : ViewModel() {

    private val _state = MutableStateFlow(MyPostulationsUiState())
    val state: StateFlow<MyPostulationsUiState> = _state.asStateFlow()

    /** True mientras la pantalla está al frente: solo entonces hay temporizador de refresco. */
    private var started = false
    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            refreshBus.events
                .filter { it == RefreshEvent.MY_POSTULATIONS }
                .collect { load() }
        }
    }

    /** La pantalla pasó al frente: recarga y arma el refresco por límite de fase. */
    fun onStart() {
        started = true
        load()
    }

    /** La pantalla salió del frente: se cancela el temporizador y no queda nada en segundo plano. */
    fun onStop() {
        started = false
        refreshJob?.cancel()
        refreshJob = null
    }

    fun load() {
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val list = getMyPostulations()
                _state.update { it.copy(postulations = list, isLoading = false) }
                scheduleRefresh()
            } catch (e: Exception) {
                _state.update { it.copy(isLoading = false, error = e.userMessage("No se pudieron cargar tus postulaciones")) }
                scheduleRefresh()
            }
        }
    }

    /**
     * Programa una recarga al próximo límite de fase ([nextMatchListRefresh], de shared).
     * Cancela el temporizador anterior: una recarga manual o del bus nunca deja dos.
     * Se llama tras cada carga, también tras un fallo: así un refresco que no llegó
     * se reintenta en el siguiente límite en vez de dejar la lista sin temporizador.
     */
    private fun scheduleRefresh() {
        refreshJob?.cancel()
        refreshJob = null
        if (!started) return
        val next = nextMatchListRefresh(_state.value.postulations.map { it.convocatory.scheduledAt }, ActiveGameRules.current) ?: return
        refreshJob = viewModelScope.launch {
            delay((next - Clock.System.now()).inWholeMilliseconds.coerceAtLeast(0))
            load()
        }
    }

    fun withdraw(postulationId: String) {
        _state.update { it.copy(withdrawingId = postulationId, withdrawError = null) }
        viewModelScope.launch {
            try {
                withdrawPostulation(postulationId)
                _state.update { it.copy(withdrawingId = null, withdrawSuccess = true) }
                load()
            } catch (e: Exception) {
                _state.update {
                    it.copy(withdrawingId = null, withdrawError = e.userMessage("No se pudo retirar la postulación"))
                }
            }
        }
    }

    fun clearWithdrawSuccess() = _state.update { it.copy(withdrawSuccess = false) }
    fun clearError() = _state.update { it.copy(error = null) }
    fun clearWithdrawError() = _state.update { it.copy(withdrawError = null) }
}
