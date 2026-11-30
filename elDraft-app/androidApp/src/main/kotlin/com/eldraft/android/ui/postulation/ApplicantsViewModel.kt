package com.eldraft.android.ui.postulation

import com.eldraft.core.network.userMessage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.android.notifications.NotificationRefreshBus
import com.eldraft.android.notifications.RefreshEvent
import com.eldraft.data.models.ApprovalOutcome
import com.eldraft.data.models.Postulation
import com.eldraft.domain.usecase.postulation.ApproveApplicantUseCase
import com.eldraft.domain.usecase.postulation.GetApplicantsUseCase
import com.eldraft.domain.usecase.postulation.RejectApplicantUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Estado de la pantalla de postulantes (vista del organizador). */
data class ApplicantsUiState(
    val applicants: List<Postulation> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    /** IDs de postulaciones con una decisión en curso (para deshabilitar botones). */
    val decidingIds: Set<String> = emptySet(),
    /**
     * El backend acaba de confirmar una aprobación. La pantalla lo consume para
     * sonar "aprobado" y lo limpia con [ApplicantsViewModel.clearApprovedConfirmed].
     */
    val approvedConfirmed: Boolean = false,
    /**
     * Con la última aprobación el partido quedó completo (lo decide el backend,
     * `ApprovalOutcome.filledMatch`). La pantalla muestra la celebración en vez del
     * sonido de "aprobado" y lo limpia con [ApplicantsViewModel.clearMatchFilled].
     */
    val matchFilled: Boolean = false,
)

class ApplicantsViewModel(
    private val getApplicants: GetApplicantsUseCase,
    private val approveApplicant: ApproveApplicantUseCase,
    private val rejectApplicant: RejectApplicantUseCase,
    private val refreshBus: NotificationRefreshBus,
) : ViewModel() {

    private val _state = MutableStateFlow(ApplicantsUiState())
    val state: StateFlow<ApplicantsUiState> = _state.asStateFlow()

    private var currentConvocatoryId: String? = null

    init {
        viewModelScope.launch {
            refreshBus.events
                .filter { it == RefreshEvent.APPLICANTS }
                .collect { currentConvocatoryId?.let { id -> load(id) } }
        }
    }

    fun load(convocatoryId: String) {
        currentConvocatoryId = convocatoryId
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val list = getApplicants(convocatoryId)
                _state.update { it.copy(applicants = list, isLoading = false) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isLoading = false, error = e.userMessage("No se pudieron cargar los postulantes"))
                }
            }
        }
    }

    fun approve(postulationId: String) = decide(postulationId, approving = true) { approveApplicant(it) }

    fun reject(postulationId: String) = decide(postulationId, approving = false) {
        ApprovalOutcome(postulation = rejectApplicant(it))
    }

    private fun decide(postulationId: String, approving: Boolean, action: suspend (String) -> ApprovalOutcome) {
        if (postulationId in _state.value.decidingIds) return
        _state.update { it.copy(decidingIds = it.decidingIds + postulationId) }
        viewModelScope.launch {
            try {
                val outcome = action(postulationId)
                val updated = outcome.postulation
                val filled = approving && outcome.filledMatch
                _state.update { s ->
                    s.copy(
                        applicants = s.applicants.map { if (it.id == updated.id) updated else it },
                        decidingIds = s.decidingIds - postulationId,
                        // Si se llenó, suena la celebración (silbatazo + fanfarria), no "aprobado".
                        approvedConfirmed = s.approvedConfirmed || (approving && !filled),
                        matchFilled = s.matchFilled || filled,
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        decidingIds = it.decidingIds - postulationId,
                        error = e.userMessage("No se pudo actualizar la postulación"),
                    )
                }
            }
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun clearApprovedConfirmed() = _state.update { it.copy(approvedConfirmed = false) }

    fun clearMatchFilled() = _state.update { it.copy(matchFilled = false) }
}
