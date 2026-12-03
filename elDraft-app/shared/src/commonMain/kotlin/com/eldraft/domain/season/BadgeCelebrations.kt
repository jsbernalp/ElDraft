package com.eldraft.domain.season

import com.eldraft.domain.usecase.season.MarkBadgesSeenUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch

/**
 * Cola de celebración de insignias, compartida por las pantallas que celebran
 * (Perfil y Tu temporada, Insignias, resumen del partido). Es un `single` de
 * Koin: qué insignias son nuevas lo decide el backend (`SeasonBadgesView.unseen`,
 * `BadgeView.newOnes`, [com.eldraft.domain.usecase.season.GetMatchCelebrationUseCase]);
 * esto solo evita celebrar dos veces la misma:
 *
 * - Mientras una pantalla tiene su celebración abierta, una recarga no la reemplaza
 *   ([next] con `current` no vacía), salvo lo que otra pantalla ya celebró.
 * - Una pantalla que sigue viva en la pila (el Perfil mientras se ve Insignias)
 *   puede tener pendiente algo que otra celebra y cierra: observa [celebrated] y
 *   poda su celebración con [pending] para no repetirla al volver.
 * - Lo ya celebrado en esta sesión no vuelve a salir en ninguna pantalla, aunque
 *   la siguiente cargue antes de que el backend registre el "visto" (el botón de la
 *   celebración del Perfil abre Insignias mientras el aviso va en camino) o si ese
 *   aviso falló. Con la app reiniciada manda el backend.
 * - Al cambiar de cuenta se vacía ([reset], lo llaman `LogoutUseCase` y
 *   `DeleteAccountUseCase`): lo que celebró A no le quita la celebración a B.
 *
 * Nada suspende: [next] se llama dentro de un `MutableStateFlow.update {}` del
 * ViewModel y [dismiss] desde un callback de UI. Por eso el conjunto vive en un
 * `MutableStateFlow` (actualización atómica, segura entre hilos en todas las
 * plataformas) y no detrás de un `Mutex`, que obligaría a suspender.
 *
 * @param scope ámbito de vida de la app para el aviso de "visto": sobrevive a la
 *   pantalla que cerró la celebración (el botón suele navegar). En tests se pasa
 *   el del `runTest`.
 */
class BadgeCelebrations(
    private val markBadgesSeen: MarkBadgesSeenUseCase,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {

    private val _celebrated = MutableStateFlow<Set<BadgeKey>>(emptySet())

    /**
     * Lo celebrado (y cerrado) en esta sesión, en cualquier pantalla. Cambia con
     * cada [dismiss] y se vacía con [reset]. Las pantallas lo observan para podar
     * con [pending] la celebración que tengan abierta.
     */
    val celebrated: StateFlow<Set<BadgeKey>> = _celebrated.asStateFlow()

    /** [current] sin lo que ya se celebró en esta sesión (en esta u otra pantalla). */
    fun pending(current: List<BadgeKey>): List<BadgeKey> {
        val done = _celebrated.value
        return current.filterNot { it in done }
    }

    /**
     * La cola tras una carga: lo que siga pendiente de [current] (la celebración
     * abierta) si queda algo; si no, las de [unseen] que aún no se celebraron en
     * esta sesión, sin repetidas.
     */
    fun next(current: List<BadgeKey>, unseen: List<BadgeKey>): List<BadgeKey> {
        val open = pending(current)
        if (open.isNotEmpty()) return open
        return pending(unseen.distinct())
    }

    /**
     * Se cerró la celebración de [keys]: no vuelven a salir y se avisa al backend
     * una sola vez por insignia, aunque dos pantallas cierren la misma a la vez.
     * El aviso corre en el ámbito de la app; si falla no se muestra nada (la
     * celebración ya se vio).
     */
    fun dismiss(keys: List<BadgeKey>) {
        if (keys.isEmpty()) return
        val before = _celebrated.getAndUpdate { it + keys }
        val fresh = keys.distinct().filterNot { it in before }
        if (fresh.isEmpty()) return
        scope.launch {
            try {
                markBadgesSeen(fresh.map { it.key })
            } catch (_: Exception) {
                // Sin aviso al usuario: la celebración ya se vio.
            }
        }
    }

    /** Se cerró la sesión: la siguiente cuenta celebra lo suyo desde cero. */
    fun reset() {
        _celebrated.value = emptySet()
    }
}
