package com.eldraft.android.ui.season

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.core.network.userMessage
import com.eldraft.data.models.Season
import com.eldraft.domain.season.BadgeCelebrations
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.season.SeasonBadgesView
import com.eldraft.domain.season.SeasonQuestsView
import com.eldraft.domain.season.StreakView
import com.eldraft.domain.usecase.season.GetSeasonUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Estado de "Tu temporada" (y del chip de racha y la celebración de insignias del
 * Perfil). [streak], [quests] y [badges] salen de `shared` ([StreakView.of],
 * [SeasonQuestsView.of], [SeasonBadgesView.of]) para que iOS muestre lo mismo.
 *
 * - [quests]: null si el backend no trae retos (la tarjeta no se pinta).
 * - [badges]: null si el backend no informa insignias (backend viejo): no hay
 *   fila de insignias ni celebración.
 * - [celebration]: insignias ganadas que aún no se celebraron; mientras no esté
 *   vacía la pantalla muestra la celebración, y al cerrarla se marcan vistas.
 */
data class SeasonUiState(
    val isLoading: Boolean = true,
    val season: Season? = null,
    val streak: StreakView? = null,
    val quests: SeasonQuestsView? = null,
    val badges: SeasonBadgesView? = null,
    val celebration: List<BadgeKey> = emptyList(),
    val error: String? = null,
)

class SeasonViewModel(
    private val getSeason: GetSeasonUseCase,
    private val celebrations: BadgeCelebrations,
) : ViewModel() {

    private val _state = MutableStateFlow(SeasonUiState())
    val state: StateFlow<SeasonUiState> = _state.asStateFlow()

    init {
        // Lo que otra pantalla celebre y cierre deja de estar pendiente aquí, aunque
        // esta siga viva en la pila: al volver no sale ni un frame de esa celebración.
        viewModelScope.launch {
            celebrations.celebrated.collect {
                _state.update { s -> s.copy(celebration = celebrations.pending(s.celebration)) }
            }
        }
    }

    /** Carga (o recarga) la temporada. Si falla, conserva lo último cargado y publica el error. */
    fun load() {
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val season = getSeason()
                val badges = SeasonBadgesView.of(season)
                _state.update {
                    it.copy(
                        isLoading = false,
                        season = season,
                        streak = StreakView.of(season),
                        quests = SeasonQuestsView.of(season),
                        badges = badges,
                        celebration = celebrations.next(it.celebration, badges?.unseen.orEmpty()),
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isLoading = false, error = e.userMessage("No se pudo cargar tu temporada"))
                }
            }
        }
    }

    /** Se cerró la celebración: no vuelve a salir y las insignias quedan vistas. */
    fun dismissCelebration() {
        val keys = _state.value.celebration
        if (keys.isEmpty()) return
        _state.update { it.copy(celebration = emptyList()) }
        celebrations.dismiss(keys)
    }
}
