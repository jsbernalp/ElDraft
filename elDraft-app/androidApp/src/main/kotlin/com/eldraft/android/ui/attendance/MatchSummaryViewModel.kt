package com.eldraft.android.ui.attendance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.core.network.userMessage
import com.eldraft.data.models.MatchSummary
import com.eldraft.domain.match.Arrival
import com.eldraft.domain.match.arrivalOf
import com.eldraft.domain.profile.CromoTier
import com.eldraft.domain.profile.CromoTierProgress
import com.eldraft.domain.season.BadgeCelebrations
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.season.MatchBadgesView
import com.eldraft.domain.season.MatchPointsView
import com.eldraft.domain.season.StreakView
import com.eldraft.domain.usecase.attendance.GetMatchSummaryUseCase
import com.eldraft.domain.usecase.season.GetMatchCelebrationUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Estado del resumen del partido tras escanear el QR. [arrival], [tierProgress],
 * [points], [streak] y [badges] salen de `shared` ([arrivalOf], [CromoTier.progress],
 * [MatchPointsView.of], [StreakView.of], [MatchBadgesView.of]) para que iOS diga lo
 * mismo; son null si el backend no informó el dato (sin puntos: partido anterior a
 * la temporada; sin racha: no tiene ficha de jugador; sin insignias: nada en juego
 * ni ganado).
 *
 * [celebration]: insignias ganadas con este partido que aún no se celebraron
 * ([GetMatchCelebrationUseCase]); al cerrar la celebración se marcan vistas.
 */
data class MatchSummaryUiState(
    val isLoading: Boolean = true,
    val summary: MatchSummary? = null,
    val arrival: Arrival? = null,
    val tierProgress: CromoTierProgress? = null,
    val points: MatchPointsView? = null,
    val streak: StreakView? = null,
    val badges: MatchBadgesView? = null,
    val celebration: List<BadgeKey> = emptyList(),
    val error: String? = null,
)

class MatchSummaryViewModel(
    private val getMatchSummary: GetMatchSummaryUseCase,
    private val getMatchCelebration: GetMatchCelebrationUseCase,
    private val celebrations: BadgeCelebrations,
) : ViewModel() {

    private val _state = MutableStateFlow(MatchSummaryUiState())
    val state: StateFlow<MatchSummaryUiState> = _state.asStateFlow()

    init {
        // Lo que otra pantalla celebre y cierre deja de estar pendiente aquí, aunque
        // esta siga viva en la pila: al volver no sale ni un frame de esa celebración.
        viewModelScope.launch {
            celebrations.celebrated.collect {
                _state.update { s -> s.copy(celebration = celebrations.pending(s.celebration)) }
            }
        }
    }

    fun load(convocatoryId: String) {
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            val badges: MatchBadgesView?
            try {
                val summary = getMatchSummary(convocatoryId)
                val total = summary.totalMatches
                val pct = summary.attendancePct
                badges = MatchBadgesView.of(summary.badges)
                _state.update {
                    it.copy(
                        isLoading = false,
                        summary = summary,
                        arrival = arrivalOf(summary.minutesBeforeStart),
                        tierProgress = if (total != null && pct != null) CromoTier.progress(total, pct) else null,
                        points = MatchPointsView.of(summary.points),
                        streak = summary.streak?.let { streak -> StreakView.of(streak) },
                        badges = badges,
                    )
                }
            } catch (e: Exception) {
                // 403 (no participa) y 404 (no escaneó) traen el motivo del backend.
                _state.update {
                    it.copy(isLoading = false, error = e.userMessage("No se pudo cargar el resumen del partido"))
                }
                return@launch
            }
            // Ganó insignias con este partido: se celebran las que siguen sin verse.
            // El resumen no depende de esto; si falla, el caso de uso devuelve vacía.
            val toCelebrate = getMatchCelebration(badges)
            _state.update { it.copy(celebration = celebrations.next(it.celebration, toCelebrate)) }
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
