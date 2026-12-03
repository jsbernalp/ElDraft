package com.eldraft.android.ui.season

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.core.network.userMessage
import com.eldraft.domain.season.LeagueResultView
import com.eldraft.domain.season.LeagueView
import com.eldraft.domain.usecase.season.GetCurrentLeagueUseCase
import com.eldraft.domain.usecase.season.MarkLeagueResultSeenUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Estado de la pantalla Liga del barrio.
 *
 * - [league]: la liga ya resuelta por `shared` ([LeagueView.of]); null hasta la
 *   primera carga buena (si una recarga falla, se conserva la anterior).
 * - [celebration]: el resultado de subida o bajada aún no visto
 *   ([LeagueResultView.celebrate]) y que no se descartó en esta sesión; al cerrar el
 *   overlay se marca visto.
 */
data class LeagueUiState(
    val isLoading: Boolean = true,
    val league: LeagueView? = null,
    val celebration: LeagueResultView? = null,
    val error: String? = null,
)

class LeagueViewModel(
    private val getLeague: GetCurrentLeagueUseCase,
    private val markResultSeen: MarkLeagueResultSeenUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(LeagueUiState())
    val state: StateFlow<LeagueUiState> = _state.asStateFlow()

    /** Semanas cuya celebración ya se cerró en esta sesión: no reaparecen al recargar. */
    private val dismissedWeeks = mutableSetOf<String>()

    fun load() {
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val league = getLeague()
                _state.update {
                    it.copy(
                        isLoading = false,
                        league = league,
                        celebration = league.pendingCelebration(dismissedWeeks),
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isLoading = false, error = e.userMessage("No se pudo cargar tu liga"))
                }
            }
        }
    }

    /**
     * Se cerró la celebración: no reaparece en esta sesión y se marca vista en el
     * backend. Si el aviso falla no se muestra error ni se vuelve a celebrar; la
     * próxima sesión lo reintenta.
     */
    fun dismissCelebration() {
        val result = _state.value.celebration ?: return
        dismissedWeeks += result.weekStart
        _state.update { it.copy(celebration = null) }
        viewModelScope.launch {
            try {
                markResultSeen(result.weekStart)
            } catch (e: Exception) {
                logQuietly("No se pudo marcar visto el resultado de liga ${result.weekStart}", e)
            }
        }
    }
}

private const val TAG = "LeagueViewModel"

/** `Log.w` sin romper los tests de JVM, donde `android.util.Log` no está implementado. */
private fun logQuietly(message: String, e: Exception) {
    try {
        Log.w(TAG, message, e)
    } catch (_: RuntimeException) {
        // Tests unitarios: el stub de android.jar lanza "not mocked".
    }
}
