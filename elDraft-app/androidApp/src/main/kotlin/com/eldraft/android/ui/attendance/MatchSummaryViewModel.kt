package com.eldraft.android.ui.attendance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.core.network.userMessage
import com.eldraft.data.models.MatchSummary
import com.eldraft.domain.match.Arrival
import com.eldraft.domain.match.arrivalOf
import com.eldraft.domain.profile.CromoTier
import com.eldraft.domain.profile.CromoTierProgress
import com.eldraft.domain.season.MatchPointsView
import com.eldraft.domain.season.StreakView
import com.eldraft.domain.usecase.attendance.GetMatchSummaryUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Estado del resumen del partido tras escanear el QR. [arrival], [tierProgress],
 * [points] y [streak] salen de `shared` ([arrivalOf], [CromoTier.progress],
 * [MatchPointsView.of], [StreakView.of]) para que iOS diga lo mismo; son null si
 * el backend no informó el dato (sin puntos: partido anterior a la temporada; sin
 * racha: no tiene ficha de jugador).
 */
data class MatchSummaryUiState(
    val isLoading: Boolean = true,
    val summary: MatchSummary? = null,
    val arrival: Arrival? = null,
    val tierProgress: CromoTierProgress? = null,
    val points: MatchPointsView? = null,
    val streak: StreakView? = null,
    val error: String? = null,
)

class MatchSummaryViewModel(
    private val getMatchSummary: GetMatchSummaryUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(MatchSummaryUiState())
    val state: StateFlow<MatchSummaryUiState> = _state.asStateFlow()

    fun load(convocatoryId: String) {
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val summary = getMatchSummary(convocatoryId)
                val total = summary.totalMatches
                val pct = summary.attendancePct
                _state.update {
                    it.copy(
                        isLoading = false,
                        summary = summary,
                        arrival = arrivalOf(summary.minutesBeforeStart),
                        tierProgress = if (total != null && pct != null) CromoTier.progress(total, pct) else null,
                        points = MatchPointsView.of(summary.points),
                        streak = summary.streak?.let { streak -> StreakView.of(streak) },
                    )
                }
            } catch (e: Exception) {
                // 403 (no participa) y 404 (no escaneó) traen el motivo del backend.
                _state.update {
                    it.copy(isLoading = false, error = e.userMessage("No se pudo cargar el resumen del partido"))
                }
            }
        }
    }
}
