package com.eldraft.android.ui.season

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.core.network.userMessage
import com.eldraft.data.models.Season
import com.eldraft.domain.season.StreakView
import com.eldraft.domain.usecase.season.GetSeasonUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Estado de "Tu temporada" (y del chip de racha del Perfil). [streak] sale de
 * `shared` ([StreakView.of]) para que iOS muestre la misma racha visible, el mismo
 * estado y los mismos días restantes.
 */
data class SeasonUiState(
    val isLoading: Boolean = true,
    val season: Season? = null,
    val streak: StreakView? = null,
    val error: String? = null,
)

class SeasonViewModel(
    private val getSeason: GetSeasonUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(SeasonUiState())
    val state: StateFlow<SeasonUiState> = _state.asStateFlow()

    /** Carga (o recarga) la temporada. Si falla, conserva lo último cargado y publica el error. */
    fun load() {
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val season = getSeason()
                _state.update {
                    it.copy(isLoading = false, season = season, streak = StreakView.of(season))
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isLoading = false, error = e.userMessage("No se pudo cargar tu temporada"))
                }
            }
        }
    }
}
