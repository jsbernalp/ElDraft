package com.eldraft.domain.rules

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Las reglas vigentes en este proceso. Arrancan en [GameRules.PRODUCTION] y solo
 * las cambia `SyncGameRulesUseCase` con lo que publica el backend.
 *
 * Vive solo en memoria a propósito: si se guardara, un perfil de pruebas
 * persistido podría aplicarse contra producción con el backend caído. Cada
 * arranque de la app empieza en producción hasta la primera sincronización.
 */
object ActiveGameRules {
    private val state = MutableStateFlow(GameRules.PRODUCTION)

    /** Flujo de las reglas vigentes, para recomponer cuando llegan unas nuevas. */
    val rules: StateFlow<GameRules> = state.asStateFlow()

    /** Reglas vigentes ahora mismo. Las funciones sin `rules` explícito leen de aquí. */
    val current: GameRules get() = state.value

    /** True si el backend dijo `profile = testing` en la última sincronización válida. */
    val isTesting: Boolean get() = state.value.isTesting

    internal fun update(rules: GameRules) {
        state.value = rules
    }

    /**
     * Vuelve a [GameRules.PRODUCTION]. La usan los tests para no dejar estado
     * global entre casos, y las herramientas de prueba cuando el backend responde
     * que el perfil ya no está activo.
     */
    fun reset() {
        state.value = GameRules.PRODUCTION
    }
}
