package com.eldraft.android.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eldraft.android.data.TierSeenStore
import com.eldraft.core.network.userMessage
import com.eldraft.data.models.PlayerProfile
import com.eldraft.data.models.UpdateProfileRequest
import com.eldraft.data.models.User
import com.eldraft.domain.repository.AuthRepository
import com.eldraft.domain.profile.CromoTier
import com.eldraft.domain.repository.ProfileRepository
import com.eldraft.domain.usecase.auth.GetMyAccountUseCase
import com.eldraft.domain.usecase.auth.DeleteAccountUseCase
import com.eldraft.domain.usecase.auth.LogoutUseCase
import com.eldraft.domain.usecase.auth.UpdateAccountUseCase
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ProfileEditUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    /** Datos de cuenta (nombre, avatar, email, phone). */
    val user: User? = null,
    /** Ficha técnica actual (puede ser null si no hizo onboarding aún). */
    val profile: PlayerProfile? = null,
    /** true una vez que guardado OK — la pantalla debe hacer popBackStack. */
    val saved: Boolean = false,
    /** true cuando el logout fue exitoso — navegar a Login. */
    val loggedOut: Boolean = false,
    /** true mientras se borra la cuenta; bloquea el diálogo para no repetir la llamada. */
    val isDeleting: Boolean = false,
    val error: String? = null,
    /**
     * El Cromo subió a este nivel desde la última vez que se vio en este teléfono.
     * La pantalla celebra y lo limpia con [ProfileEditViewModel.clearLevelUp].
     */
    val levelUp: CromoTier? = null,
)

class ProfileEditViewModel(
    private val getMyAccount: GetMyAccountUseCase,
    private val updateAccount: UpdateAccountUseCase,
    private val logout: LogoutUseCase,
    private val deleteAccount: DeleteAccountUseCase,
    private val authRepository: AuthRepository,
    private val profileRepository: ProfileRepository,
    private val tierSeenStore: TierSeenStore,
) : ViewModel() {

    private val _state = MutableStateFlow(ProfileEditUiState())
    val state: StateFlow<ProfileEditUiState> = _state.asStateFlow()

    /** Serializa [checkLevelUp]: dos cargas solapadas no celebran dos veces. */
    private val levelCheck = Mutex()

    init {
        load()
    }

    /**
     * Carga cuenta y ficha. Solo el tab Perfil pasa [checkLevelUp] = true: es el
     * único que muestra la celebración, y como la comprobación guarda el nivel
     * visto, otra pantalla que la hiciera (la de edición usa su propia instancia)
     * se comería la subida sin enseñarla.
     */
    fun load(checkLevelUp: Boolean = false) {
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val userId = authRepository.currentUserId()
                // Usamos runCatching en cada async individual para que un fallo en uno
                // no cancele el scope padre antes de que el catch lo pueda atrapar.
                val userResult = runCatching { getMyAccount() }
                val profileResult = runCatching {
                    userId?.let { profileRepository.getProfile(it) }
                }
                val user = userResult.getOrElse { throw it }
                val profile = profileResult.getOrNull()
                _state.update { it.copy(isLoading = false, user = user, profile = profile) }
                if (checkLevelUp && userId != null && profile != null) checkLevelUp(userId, profile)
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        error = e.userMessage("No se pudo cargar tu perfil")
                    )
                }
            }
        }
    }

    /**
     * Guarda nombre + avatar (cuenta) Y ficha técnica en paralelo.
     * Si la ficha es null (usuario sin onboarding) solo guarda la cuenta.
     */
    fun save(
        name: String,
        avatarUrl: String?,
        phone: String?,
        positionPrimary: String,
        positionSecondary: String?,
        dominantFoot: String,
        height: Int?,
        build: String?,
    ) {
        if (_state.value.isSaving) return
        _state.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            try {
                val updatedUser = updateAccount(
                    name = name.trim(),
                    avatarUrl = avatarUrl?.trim()?.ifBlank { null },
                )

                // Actualizar teléfono si cambió
                if (!phone.isNullOrBlank()) {
                    authRepository.updatePhone(phone.trim())
                }

                val userId = authRepository.currentUserId()
                val updatedProfile = userId?.let {
                    runCatching {
                        profileRepository.updateProfile(
                            playerId = it,
                            request = UpdateProfileRequest(
                                positionPrimary = positionPrimary,
                                positionSecondary = positionSecondary?.ifBlank { null },
                                dominantFoot = dominantFoot,
                                height = height,
                                build = build?.ifBlank { null },
                            )
                        )
                    }.getOrNull()
                }

                _state.update {
                    it.copy(
                        isSaving = false,
                        saved = true,
                        user = updatedUser,
                        profile = updatedProfile ?: it.profile,
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isSaving = false,
                        error = e.userMessage("No se pudo guardar el perfil"),
                    )
                }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            try {
                logout.invoke()
                _state.update { it.copy(loggedOut = true) }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage("No se pudo cerrar la sesión")) }
            }
        }
    }

    /**
     * Borra la cuenta. Irreversible: la pantalla debe pedir confirmación antes.
     *
     * Reutiliza `loggedOut` para navegar porque el destino es el mismo (Login) y el
     * usuario ya no tiene sesión en ninguno de los dos casos.
     */
    fun deleteAccount() {
        viewModelScope.launch {
            _state.update { it.copy(isDeleting = true, error = null) }
            try {
                deleteAccount.invoke()
                _state.update { it.copy(isDeleting = false, loggedOut = true) }
            } catch (e: Exception) {
                // Si falla, la cuenta sigue viva y la sesión intacta: el usuario se
                // queda donde estaba y puede reintentar.
                _state.update {
                    it.copy(
                        isDeleting = false,
                        error = e.userMessage("No se pudo borrar la cuenta. Tu cuenta sigue activa."),
                    )
                }
            }
        }
    }

    /**
     * Compara el nivel actual con el último visto por este usuario: si subió, lo
     * publica en `levelUp`; si cambió (subió o bajó), guarda el nuevo. La primera
     * vez solo guarda. Un fallo de DataStore no rompe el perfil: sin celebración.
     *
     * Leer y guardar van bajo [levelCheck]: sin él, dos cargas en paralelo leerían
     * el mismo nivel viejo antes de que ninguna guarde el nuevo y lo celebrarían
     * dos veces.
     */
    private suspend fun checkLevelUp(userId: String, profile: PlayerProfile) = levelCheck.withLock {
        val current = CromoTier.of(profile.totalMatches, profile.attendancePct)
        val previous = runCatching { tierSeenStore.lastSeenTier(userId) }.getOrNull()
        if (CromoTier.didLevelUp(previous, current)) _state.update { it.copy(levelUp = current) }
        if (previous != current) runCatching { tierSeenStore.setLastSeenTier(userId, current) }
    }

    fun clearLevelUp() = _state.update { it.copy(levelUp = null) }

    fun clearError() = _state.update { it.copy(error = null) }
    fun clearSaved() = _state.update { it.copy(saved = false) }
}
