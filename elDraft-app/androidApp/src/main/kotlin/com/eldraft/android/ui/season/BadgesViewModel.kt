package com.eldraft.android.ui.season

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.core.network.userMessage
import com.eldraft.domain.season.BadgeCelebrations
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.season.BadgeView
import com.eldraft.domain.usecase.season.GetBadgesUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Estado de la pantalla Insignias.
 *
 * - [badges]: la rejilla ya ordenada por `shared` ([BadgeView.of]); null hasta la
 *   primera carga buena (si una recarga falla, se conserva la anterior).
 * - [celebration]: las ganadas sin celebrar ([BadgeView.newOnes]); al cerrar la
 *   celebración se marcan vistas.
 */
data class BadgesUiState(
    val isLoading: Boolean = true,
    val badges: List<BadgeView>? = null,
    val celebration: List<BadgeKey> = emptyList(),
    val error: String? = null,
)

class BadgesViewModel(
    private val getBadges: GetBadgesUseCase,
    private val celebrations: BadgeCelebrations,
) : ViewModel() {

    private val _state = MutableStateFlow(BadgesUiState())
    val state: StateFlow<BadgesUiState> = _state.asStateFlow()

    init {
        // Lo que otra pantalla celebre y cierre deja de estar pendiente aquí, aunque
        // esta siga viva en la pila: al volver no sale ni un frame de esa celebración.
        viewModelScope.launch {
            celebrations.celebrated.collect {
                _state.update { s -> s.copy(celebration = celebrations.pending(s.celebration)) }
            }
        }
    }

    fun load() {
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val badges = getBadges()
                _state.update {
                    it.copy(
                        isLoading = false,
                        badges = badges,
                        celebration = celebrations.next(it.celebration, BadgeView.newOnes(badges)),
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isLoading = false, error = e.userMessage("No se pudieron cargar tus insignias"))
                }
            }
        }
    }

    /** Se cerró la celebración: las celebradas dejan de ser nuevas aquí y en el backend. */
    fun dismissCelebration() {
        val keys = _state.value.celebration
        if (keys.isEmpty()) return
        _state.update { state ->
            state.copy(
                celebration = emptyList(),
                badges = state.badges?.map { if (it.key in keys) it.copy(seen = true) else it },
            )
        }
        celebrations.dismiss(keys)
    }
}
