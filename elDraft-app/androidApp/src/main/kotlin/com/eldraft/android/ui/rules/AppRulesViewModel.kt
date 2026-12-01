package com.eldraft.android.ui.rules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.domain.rules.GameRules
import com.eldraft.domain.usecase.rules.ObserveGameRulesUseCase
import com.eldraft.domain.usecase.rules.SyncGameRulesUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Reglas de juego vigentes (plazos del QR, fin del partido, anticipación al crear…)
 * para toda la app. [rules] arranca en producción y sigue a lo que diga el backend
 * (`GET /api/v1/rules`); [onStart] se llama en cada `ON_START` de la app, así que
 * si el backend se reinicia con o sin el perfil de pruebas basta con mandar la app
 * al fondo y volver.
 */
class AppRulesViewModel(
    private val sync: SyncGameRulesUseCase,
    observe: ObserveGameRulesUseCase,
) : ViewModel() {

    val rules: StateFlow<GameRules> = observe()

    private var syncing: Job? = null

    /** Pide las reglas al backend. Sin red o con un backend viejo se quedan las vigentes. */
    fun onStart() {
        if (syncing?.isActive == true) return
        syncing = viewModelScope.launch {
            try {
                sync()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // La sync no lanza salvo cancelación; si algún día lo hace, se quedan las vigentes.
            }
        }
    }
}
