package com.eldraft.android.ui.profile

import com.eldraft.android.MainDispatcherRule
import com.eldraft.android.data.TierSeenStore
import com.eldraft.data.models.LoginResponse
import com.eldraft.data.models.PlayerProfile
import com.eldraft.data.models.UpdateProfileRequest
import com.eldraft.data.models.User
import com.eldraft.domain.auth.IdentitySessionCleaner
import com.eldraft.domain.profile.CromoTier
import com.eldraft.domain.repository.AuthRepository
import com.eldraft.domain.repository.ProfileRepository
import com.eldraft.domain.season.BadgeCelebrations
import com.eldraft.domain.usecase.auth.DeleteAccountUseCase
import com.eldraft.domain.usecase.auth.GetMyAccountUseCase
import com.eldraft.domain.usecase.auth.LogoutUseCase
import com.eldraft.domain.usecase.auth.UpdateAccountUseCase
import com.eldraft.domain.usecase.season.MarkBadgesSeenUseCase
import com.eldraft.android.ui.season.FakeBadgeRepository
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private class FakeAuthRepository(var userId: String?) : AuthRepository {
    override suspend fun currentUserId(): String? = userId
    override suspend fun getMe(): User = User(id = userId ?: "anon", name = "Jugador")

    override suspend fun login(firebaseToken: String): LoginResponse = error("no usado")
    override suspend fun updatePhone(phone: String) = error("no usado")
    override suspend fun registerFcmToken(token: String) = error("no usado")
    override suspend fun updateLocation(lat: Double, lng: Double) = error("no usado")
    override suspend fun hasSession(): Boolean = error("no usado")
    override suspend fun logout() = error("no usado")
    override suspend fun updateAccount(name: String, avatarUrl: String?): User = error("no usado")
    override suspend fun deleteAccount() = error("no usado")
}

private class FakeProfileRepository(var totalMatches: Int, var attendancePct: Double = 100.0) : ProfileRepository {
    override suspend fun getProfile(playerId: String) = PlayerProfile(
        userId = playerId,
        positionPrimary = "Delantero",
        dominantFoot = "Derecha",
        totalMatches = totalMatches,
        attendancePct = attendancePct,
    )

    override suspend fun updateProfile(playerId: String, request: UpdateProfileRequest): PlayerProfile = error("no usado")
}

/**
 * El DataStore real en memoria: una entrada por usuario. La lectura cede el hilo
 * después de leer, como haría DataStore, para que dos comprobaciones en paralelo
 * puedan leer el mismo valor viejo antes de que ninguna escriba.
 */
private class InMemoryTierSeenStore : TierSeenStore {
    val seen = mutableMapOf<String, CromoTier>()
    var writes = 0
    override suspend fun lastSeenTier(userId: String): CromoTier? {
        val tier = seen[userId]
        yield()
        return tier
    }
    override suspend fun setLastSeenTier(userId: String, tier: CromoTier) {
        writes++
        seen[userId] = tier
    }
}

/** Cola de celebración real sin uso aquí: logout y borrado solo llaman a `reset()`. */
private fun noCelebrations() = BadgeCelebrations(MarkBadgesSeenUseCase(FakeBadgeRepository()))

private object NoopIdentityCleaner : IdentitySessionCleaner {
    override suspend fun clear() = Unit
}

class ProfileEditViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    /** Como lo usa la pantalla de edición: solo la carga del `init`. */
    private fun viewModel(auth: FakeAuthRepository, profiles: FakeProfileRepository, store: TierSeenStore) =
        ProfileEditViewModel(
            getMyAccount = GetMyAccountUseCase(auth),
            updateAccount = UpdateAccountUseCase(auth),
            logout = LogoutUseCase(auth, NoopIdentityCleaner, noCelebrations()),
            deleteAccount = DeleteAccountUseCase(auth, NoopIdentityCleaner, noCelebrations()),
            authRepository = auth,
            profileRepository = profiles,
            tierSeenStore = store,
        )

    /** Como lo usa el tab Perfil: la carga del `init` más la que comprueba el nivel. */
    private fun profileTab(auth: FakeAuthRepository, profiles: FakeProfileRepository, store: TierSeenStore) =
        viewModel(auth, profiles, store).apply { load(checkLevelUp = true) }

    @Test
    fun primera_vez_que_ve_su_cromo_no_celebra_pero_guarda_el_nivel() = runTest {
        val store = InMemoryTierSeenStore()
        val vm = profileTab(FakeAuthRepository("u1"), FakeProfileRepository(totalMatches = 25), store)

        advanceUntilIdle()

        assertNull(vm.state.value.levelUp)
        assertEquals(CromoTier.TITULAR, store.seen["u1"])
    }

    @Test
    fun subir_de_nivel_desde_lo_ultimo_visto_celebra_y_guarda() = runTest {
        val store = InMemoryTierSeenStore().apply { seen["u1"] = CromoTier.TITULAR }
        val vm = profileTab(FakeAuthRepository("u1"), FakeProfileRepository(totalMatches = 40), store)

        advanceUntilIdle()

        assertEquals(CromoTier.CRACK, vm.state.value.levelUp)
        assertEquals(CromoTier.CRACK, store.seen["u1"])

        vm.clearLevelUp()
        assertNull(vm.state.value.levelUp)
    }

    @Test
    fun recargar_tras_celebrar_no_vuelve_a_celebrar() = runTest {
        val store = InMemoryTierSeenStore().apply { seen["u1"] = CromoTier.TITULAR }
        val vm = profileTab(FakeAuthRepository("u1"), FakeProfileRepository(totalMatches = 40), store)
        advanceUntilIdle()
        vm.clearLevelUp()

        vm.load(checkLevelUp = true)
        advanceUntilIdle()

        assertNull(vm.state.value.levelUp)
    }

    @Test
    fun bajar_de_nivel_no_celebra_pero_guarda_el_nuevo() = runTest {
        // 80 partidos con 90 % de asistencia: deja de ser Ídolo y queda en Crack.
        val store = InMemoryTierSeenStore().apply { seen["u1"] = CromoTier.IDOLO }
        val vm = profileTab(FakeAuthRepository("u1"), FakeProfileRepository(totalMatches = 80, attendancePct = 90.0), store)

        advanceUntilIdle()

        assertNull(vm.state.value.levelUp)
        assertEquals(CromoTier.CRACK, store.seen["u1"])
    }

    @Test
    fun otro_usuario_en_el_mismo_telefono_no_hereda_el_nivel_visto() = runTest {
        val store = InMemoryTierSeenStore().apply { seen["u1"] = CromoTier.NOVATO }
        val vm = profileTab(FakeAuthRepository("u2"), FakeProfileRepository(totalMatches = 45), store)

        advanceUntilIdle()

        // u2 nunca vio su Cromo aquí: es su primera vez, no una subida desde el Novato de u1.
        assertNull(vm.state.value.levelUp)
        assertEquals(CromoTier.CRACK, store.seen["u2"])
        assertEquals(CromoTier.NOVATO, store.seen["u1"])
    }

    @Test
    fun la_pantalla_de_edicion_no_comprueba_ni_guarda_el_nivel() = runTest {
        // Subió de Titular a Crack: si la edición guardara el nivel, el tab ya no
        // encontraría la subida y la celebración se perdería.
        val store = InMemoryTierSeenStore().apply { seen["u1"] = CromoTier.TITULAR }
        val vm = viewModel(FakeAuthRepository("u1"), FakeProfileRepository(totalMatches = 40), store)
        advanceUntilIdle()

        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.levelUp)
        assertEquals(CromoTier.TITULAR, store.seen["u1"])
        assertEquals(0, store.writes)
    }

    @Test
    fun dos_cargas_solapadas_del_tab_celebran_una_sola_vez() = runTest {
        val store = InMemoryTierSeenStore().apply { seen["u1"] = CromoTier.TITULAR }
        val vm = profileTab(FakeAuthRepository("u1"), FakeProfileRepository(totalMatches = 40), store)
        vm.load(checkLevelUp = true)

        advanceUntilIdle()

        // Cada celebración va con su escritura: una sola escritura = un solo levelUp.
        // Sin serializar, las dos leerían Titular y las dos celebrarían.
        assertEquals(CromoTier.CRACK, vm.state.value.levelUp)
        assertEquals(1, store.writes)
    }
}
