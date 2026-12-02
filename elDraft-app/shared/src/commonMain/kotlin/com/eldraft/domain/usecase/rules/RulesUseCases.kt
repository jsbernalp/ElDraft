package com.eldraft.domain.usecase.rules

import com.eldraft.domain.repository.RulesRepository
import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.GameRules
import kotlinx.coroutines.flow.StateFlow
import kotlin.coroutines.cancellation.CancellationException

/**
 * Trae las reglas del backend y las deja vigentes en [ActiveGameRules].
 *
 * Nunca propaga un fallo de red ni de formato: un backend viejo (404), sin red o
 * con un JSON ilegible deja lo que había (al arrancar, producción) y devuelve
 * eso. Un DTO incoherente se toma como producción (`GameRules.of`). Solo la
 * cancelación se propaga; por ella lleva `@Throws`, para que iOS la reciba como
 * error y no como un crash.
 *
 * Android la llama en cada `ON_START`; iOS al arrancar y al volver al frente.
 */
class SyncGameRulesUseCase(
    private val repository: RulesRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(): GameRules {
        val dto = try {
            repository.fetchRules()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return ActiveGameRules.current
        }
        val rules = GameRules.of(dto)
        ActiveGameRules.update(rules)
        return rules
    }
}

/**
 * Flujo de las reglas vigentes (arranca en producción). Para la UI que debe
 * recomponer cuando llegan reglas nuevas; `value.isTesting` es el flag del
 * perfil de pruebas (franja y herramientas de prueba).
 */
class ObserveGameRulesUseCase {
    operator fun invoke(): StateFlow<GameRules> = ActiveGameRules.rules
}
