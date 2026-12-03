package com.eldraft.android.ui.season

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.core.network.userMessage
import com.eldraft.data.models.Season
import com.eldraft.domain.season.BadgeCelebrations
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.season.CardNotice
import com.eldraft.domain.season.DisciplineView
import com.eldraft.domain.season.LeagueSummaryView
import com.eldraft.domain.season.SeasonBadgesView
import com.eldraft.domain.season.SeasonQuestsView
import com.eldraft.domain.season.StreakView
import com.eldraft.domain.usecase.season.GetSeasonUseCase
import com.eldraft.domain.usecase.season.MarkCardsSeenUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Estado de "Tu temporada" (y del chip de racha y la celebración de insignias del
 * Perfil). [streak], [quests], [badges] y [discipline] salen de `shared`
 * ([StreakView.of], [SeasonQuestsView.of], [SeasonBadgesView.of],
 * [DisciplineView.of]) para que iOS muestre lo mismo.
 *
 * - [quests]: null si el backend no trae retos (la tarjeta no se pinta).
 * - [badges]: null si el backend no informa insignias (backend viejo): no hay
 *   fila de insignias ni celebración.
 * - [discipline]: tarjetas activas; null si el backend no informa disciplina
 *   (backend anterior a la capa 3c): no hay sección Disciplina.
 * - [league]: resumen de la Liga del barrio ([LeagueSummaryView.of]); null si el
 *   backend no manda `league` (backend anterior a la capa 3d): no hay tarjeta.
 * - [celebration]: insignias ganadas que aún no se celebraron; mientras no esté
 *   vacía la pantalla muestra la celebración, y al cerrarla se marcan vistas.
 * - [cardNotice]: aviso de tarjetas sin ver ([DisciplineView.notice]); null si no
 *   hay o si ya se cerró en esta sesión. Solo lo muestra el Perfil.
 */
data class SeasonUiState(
    val isLoading: Boolean = true,
    val season: Season? = null,
    val streak: StreakView? = null,
    val quests: SeasonQuestsView? = null,
    val badges: SeasonBadgesView? = null,
    val discipline: DisciplineView? = null,
    val league: LeagueSummaryView? = null,
    val celebration: List<BadgeKey> = emptyList(),
    val cardNotice: CardNotice? = null,
    val error: String? = null,
)

class SeasonViewModel(
    private val getSeason: GetSeasonUseCase,
    private val celebrations: BadgeCelebrations,
    private val markCardsSeen: MarkCardsSeenUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(SeasonUiState())
    val state: StateFlow<SeasonUiState> = _state.asStateFlow()

    /**
     * Tarjetas cuyo aviso ya se cerró aquí. Si se recarga antes de que el backend
     * registre el visto (o si el aviso falló), siguen llegando sin ver: sin esto
     * el aviso saldría otra vez.
     */
    private val dismissedCardIds = mutableSetOf<String>()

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
                val discipline = DisciplineView.of(season)
                _state.update {
                    it.copy(
                        isLoading = false,
                        season = season,
                        streak = StreakView.of(season),
                        quests = SeasonQuestsView.of(season),
                        badges = badges,
                        discipline = discipline,
                        league = LeagueSummaryView.of(season),
                        celebration = celebrations.next(it.celebration, badges?.unseen.orEmpty()),
                        cardNotice = discipline?.pendingNotice(dismissedCardIds),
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

    /**
     * Se cerró el aviso de tarjeta: no vuelve a salir y todas sus tarjetas quedan
     * vistas. Si el visto falla no se avisa al usuario (el aviso ya se vio); la
     * próxima sesión lo reintenta.
     */
    fun dismissCardNotice() {
        val notice = _state.value.cardNotice ?: return
        dismissedCardIds += notice.ids
        _state.update { it.copy(cardNotice = null) }
        viewModelScope.launch {
            try {
                markCardsSeen(notice.ids)
            } catch (e: Exception) {
                logQuietly("No se pudo marcar vistas las tarjetas ${notice.ids}", e)
            }
        }
    }
}

private const val TAG = "SeasonViewModel"

/** `Log.w` sin romper los tests de JVM, donde `android.util.Log` no está implementado. */
private fun logQuietly(message: String, e: Exception) {
    try {
        Log.w(TAG, message, e)
    } catch (_: RuntimeException) {
        // Tests unitarios: el stub de android.jar lanza "not mocked".
    }
}
