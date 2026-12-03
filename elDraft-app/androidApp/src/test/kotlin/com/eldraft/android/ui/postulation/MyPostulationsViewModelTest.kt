package com.eldraft.android.ui.postulation

import com.eldraft.android.MainDispatcherRule
import com.eldraft.android.notifications.NotificationRefreshBus
import com.eldraft.android.notifications.RefreshEvent
import com.eldraft.android.scheduledAtIn
import com.eldraft.android.ui.team.convocatory
import com.eldraft.android.untilNextRefresh
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.ApprovalOutcome
import com.eldraft.data.models.MyPostulation
import com.eldraft.data.models.Postulation
import com.eldraft.domain.repository.PostulationRepository
import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.usecase.postulation.GetMyPostulationsUseCase
import com.eldraft.domain.usecase.postulation.WithdrawPostulationUseCase
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private class FakeMyPostulationsRepository(
    var mine: List<MyPostulation> = emptyList(),
    var failWith: Exception? = null,
) : PostulationRepository {
    var getMineCalls = 0

    override suspend fun getMine(): List<MyPostulation> {
        getMineCalls++
        failWith?.let { throw it }
        return mine
    }

    override suspend fun apply(convocatoryId: String, position: String): Postulation = error("no usado")
    override suspend fun getApplicants(convocatoryId: String): List<Postulation> = error("no usado")
    override suspend fun approve(postulationId: String): ApprovalOutcome = error("no usado")
    override suspend fun reject(postulationId: String): Postulation = error("no usado")
    override suspend fun withdraw(postulationId: String) = Unit
}

class MyPostulationsViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()

    @AfterTest fun tearDown() {
        ActiveGameRules.reset()
        main.stop()
    }

    private val bus = NotificationRefreshBus()

    private fun viewModel(repo: FakeMyPostulationsRepository) = MyPostulationsViewModel(
        GetMyPostulationsUseCase(repo), WithdrawPostulationUseCase(repo), bus,
    )

    /** Postulación a un partido que empieza en 2 min: el próximo límite es su inicio (+5 s). */
    private fun startingSoon() = FakeMyPostulationsRepository(
        mine = listOf(
            MyPostulation(
                id = "p1",
                status = "approved",
                convocatory = convocatory("c1").copy(scheduledAt = scheduledAtIn(2.minutes)),
            ),
        ),
    )

    private fun FakeMyPostulationsRepository.scheduledAts() = mine.map { it.convocatory.scheduledAt }

    // Con un timer armado no se usa advanceUntilIdle: el reloj real no avanza en tiempo
    // virtual y el timer se reprogramaría sin fin. Se usa runCurrent/advanceTimeBy.

    @Test
    fun onStart_carga_una_vez_y_publica_las_postulaciones() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo)

        vm.onStart(); runCurrent()

        assertEquals(1, repo.getMineCalls)
        assertEquals("p1", vm.state.value.postulations.single().id)
        vm.onStop()
    }

    @Test
    fun recarga_sola_al_cruzar_el_proximo_limite_y_no_antes() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo)
        vm.onStart(); runCurrent()
        val wait = untilNextRefresh(repo.scheduledAts())

        advanceTimeBy(wait - 1.seconds); runCurrent()
        assertEquals(1, repo.getMineCalls)

        advanceTimeBy(2.seconds); runCurrent()
        assertEquals(2, repo.getMineCalls)
        vm.onStop()
    }

    @Test
    fun una_recarga_que_falla_deja_el_timer_armado_para_el_siguiente_limite() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo)
        vm.onStart(); runCurrent()
        try {
            val wait = untilNextRefresh(repo.scheduledAts())

            // Es el propio timer del primer límite el que dispara la recarga que falla:
            // sin load() manual de por medio, el único timer vivo después es el del catch.
            repo.failWith = ApiException(status = 500, body = """{"code":"INTERNAL","message":"Servidor caído"}""")
            advanceTimeBy(wait + 1.seconds); runCurrent()
            assertEquals(2, repo.getMineCalls)
            assertEquals("Servidor caído", vm.state.value.error)

            // El reloj real casi no avanzó, así que el siguiente límite vuelve a quedar a ~wait
            // desde el disparo anterior; el tiempo virtual ya lleva 1 s de más, de ahí el margen.
            val next = untilNextRefresh(repo.scheduledAts())
            advanceTimeBy(next - 2.seconds); runCurrent()
            assertEquals(2, repo.getMineCalls)

            advanceTimeBy(3.seconds); runCurrent()
            assertEquals(3, repo.getMineCalls)
        } finally {
            vm.onStop() // sin esto, un assert fallido deja el timer vivo y runTest no termina
        }
    }

    @Test
    fun onStop_cancela_el_refresco_y_ya_no_recarga() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo)
        vm.onStart(); runCurrent()
        val wait = untilNextRefresh(repo.scheduledAts())

        vm.onStop()
        advanceTimeBy(wait + 10.minutes); runCurrent()

        assertEquals(1, repo.getMineCalls)
    }

    @Test
    fun dos_load_seguidos_dejan_un_solo_timer() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo)
        vm.onStart(); runCurrent()
        vm.load(); vm.load(); runCurrent()
        assertEquals(3, repo.getMineCalls)
        val wait = untilNextRefresh(repo.scheduledAts())

        advanceTimeBy(wait + 1.seconds); runCurrent()

        assertEquals(4, repo.getMineCalls)
        vm.onStop()
    }

    @Test
    fun una_recarga_del_bus_reprograma_sin_duplicar_el_timer() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo)
        vm.onStart(); runCurrent()

        bus.emit(RefreshEvent.MY_POSTULATIONS); runCurrent()
        assertEquals(2, repo.getMineCalls)
        val wait = untilNextRefresh(repo.scheduledAts())

        advanceTimeBy(wait + 1.seconds); runCurrent()

        assertEquals(3, repo.getMineCalls)
        vm.onStop()
    }

    @Test
    fun sin_onStart_las_cargas_no_arman_timer() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo)
        vm.load(); runCurrent()
        val wait = untilNextRefresh(repo.scheduledAts())

        advanceTimeBy(wait + 10.minutes); runCurrent()

        assertEquals(1, repo.getMineCalls)
    }

    @Test
    fun load_con_error_del_backend_muestra_el_mensaje_del_servidor() = runTest {
        val repo = FakeMyPostulationsRepository(
            failWith = ApiException(status = 500, body = """{"code":"INTERNAL","message":"Servidor caído"}"""),
        )
        val vm = viewModel(repo)

        vm.load(); runCurrent()

        assertEquals("Servidor caído", vm.state.value.error)
        assertEquals(false, vm.state.value.isLoading)
        vm.clearError()
        assertNull(vm.state.value.error)
    }
}
