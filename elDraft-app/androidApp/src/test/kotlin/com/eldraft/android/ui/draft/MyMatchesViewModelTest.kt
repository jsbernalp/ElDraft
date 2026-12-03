package com.eldraft.android.ui.draft

import com.eldraft.android.MainDispatcherRule
import com.eldraft.android.notifications.RefreshEvent
import com.eldraft.android.scheduledAtIn
import com.eldraft.android.untilNextRefresh
import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.android.notifications.NotificationRefreshBus
import com.eldraft.android.ui.team.FakeTeamPriorityRepository
import com.eldraft.android.ui.team.convocatory
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.Convocatory
import com.eldraft.data.models.CreateConvocatoryRequest
import com.eldraft.data.models.MapEvent
import com.eldraft.domain.repository.ConvocatoryRepository
import com.eldraft.domain.usecase.team.OpenConvocatoryToPublicUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

internal class FakeConvocatoryRepository(
    var mine: List<Convocatory> = emptyList(),
    var failWith: Exception? = null,
) : ConvocatoryRepository {
    var getMineCalls = 0
    override suspend fun create(request: CreateConvocatoryRequest): Convocatory = error("no usado")
    override suspend fun getNearby(lat: Double, lng: Double, radius: Double) = emptyList<Convocatory>()
    override suspend fun getMine(): List<Convocatory> {
        getMineCalls++
        failWith?.let { throw it }
        return mine
    }
    override suspend fun getById(id: String): Convocatory = error("no usado")
    override fun observeMapEvents(lat: Double, lng: Double, radius: Double, userId: String?): Flow<MapEvent> = emptyFlow()
    override suspend fun cancel(id: String, reason: String) = Unit
}

class MyMatchesViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() {
        ActiveGameRules.reset()
        main.stop()
    }

    private val bus = NotificationRefreshBus()

    private fun viewModel(convocatories: FakeConvocatoryRepository, priority: FakeTeamPriorityRepository) =
        MyMatchesViewModel(convocatories, bus, OpenConvocatoryToPublicUseCase(priority))

    /** Partido que empieza en 2 min: el próximo límite de fase es su inicio (+5 s). */
    private fun startingSoon() = FakeConvocatoryRepository(
        mine = listOf(convocatory("c1").copy(scheduledAt = scheduledAtIn(2.minutes))),
    )

    @Test
    fun openNow_abre_y_recarga_la_lista() = runTest {
        val convocatories = FakeConvocatoryRepository(mine = listOf(convocatory("c1", "team_only")))
        val priority = FakeTeamPriorityRepository()
        val vm = viewModel(convocatories, priority)
        vm.load(); advanceUntilIdle()
        assertEquals("team_only", vm.state.value.matches.single().status)

        // Tras abrir, el backend la devuelve ya en active.
        convocatories.mine = listOf(convocatory("c1", "active"))
        vm.openNow("c1")
        assertEquals("c1", vm.state.value.openingId)
        advanceUntilIdle()

        assertEquals(listOf("c1"), priority.opened)
        assertTrue(vm.state.value.openSuccess)
        assertNull(vm.state.value.openingId)
        assertEquals("active", vm.state.value.matches.single().status)
    }

    @Test
    fun openNow_con_error_lo_muestra_para_el_dialogo_y_recarga() = runTest {
        val convocatories = FakeConvocatoryRepository(mine = listOf(convocatory("c1", "team_only")))
        val priority = FakeTeamPriorityRepository().apply {
            failOpenWith = ApiException(
                status = 409,
                body = """{"code":"CONFLICT","message":"La convocatoria ya está abierta"}""",
            )
        }
        val vm = viewModel(convocatories, priority)
        vm.load(); advanceUntilIdle()

        convocatories.mine = listOf(convocatory("c1", "active")) // se abrió sola
        vm.openNow("c1")
        advanceUntilIdle()

        assertEquals("La convocatoria ya está abierta", vm.state.value.openError)
        assertEquals(false, vm.state.value.openSuccess)
        assertEquals("active", vm.state.value.matches.single().status)

        vm.clearOpenError()
        assertNull(vm.state.value.openError)
    }

    @Test
    fun openNow_ignora_un_segundo_toque_mientras_abre() = runTest {
        val priority = FakeTeamPriorityRepository()
        val vm = viewModel(FakeConvocatoryRepository(), priority)

        vm.openNow("c1")
        vm.openNow("c1")
        advanceUntilIdle()

        assertEquals(1, priority.opened.size)
    }

    // Con un timer armado no se puede usar advanceUntilIdle: el reloj real no avanza en
    // tiempo virtual y el timer se reprogramaría sin fin. Se usa runCurrent/advanceTimeBy.

    @Test
    fun onStart_carga_una_vez_y_deja_un_refresco_armado() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo, FakeTeamPriorityRepository())

        vm.onStart(); runCurrent()

        assertEquals(1, repo.getMineCalls)
        assertEquals(1, vm.state.value.matches.size)
        vm.onStop()
    }

    @Test
    fun recarga_sola_al_cruzar_el_proximo_limite_y_no_antes() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo, FakeTeamPriorityRepository())
        vm.onStart(); runCurrent()
        val wait = untilNextRefresh(repo.mine.map { it.scheduledAt })

        advanceTimeBy(wait - 1.seconds); runCurrent()
        assertEquals(1, repo.getMineCalls)

        advanceTimeBy(2.seconds); runCurrent()
        assertEquals(2, repo.getMineCalls)
        vm.onStop()
    }

    @Test
    fun una_recarga_que_falla_deja_el_timer_armado_para_el_siguiente_limite() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo, FakeTeamPriorityRepository())
        vm.onStart(); runCurrent()
        try {
            val wait = untilNextRefresh(repo.mine.map { it.scheduledAt })

            // Es el propio timer del primer límite el que dispara la recarga que falla:
            // sin load() manual de por medio, el único timer vivo después es el del catch.
            repo.failWith = ApiException(status = 500, body = """{"code":"INTERNAL","message":"Servidor caído"}""")
            advanceTimeBy(wait + 1.seconds); runCurrent()
            assertEquals(2, repo.getMineCalls)
            assertEquals("Servidor caído", vm.state.value.error)

            // El reloj real casi no avanzó, así que el siguiente límite vuelve a quedar a ~wait
            // desde el disparo anterior; el tiempo virtual ya lleva 1 s de más, de ahí el margen.
            val next = untilNextRefresh(repo.mine.map { it.scheduledAt })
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
        val vm = viewModel(repo, FakeTeamPriorityRepository())
        vm.onStart(); runCurrent()
        val wait = untilNextRefresh(repo.mine.map { it.scheduledAt })

        vm.onStop()
        advanceTimeBy(wait + 10.minutes); runCurrent()

        assertEquals(1, repo.getMineCalls)
    }

    @Test
    fun una_carga_que_termina_tras_onStop_no_arma_refresco() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo, FakeTeamPriorityRepository())
        val wait = untilNextRefresh(repo.mine.map { it.scheduledAt })

        vm.onStart()
        vm.onStop() // la carga aún no corrió
        runCurrent()
        advanceTimeBy(wait + 10.minutes); runCurrent()

        assertEquals(1, repo.getMineCalls)
    }

    @Test
    fun dos_load_seguidos_dejan_un_solo_timer() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo, FakeTeamPriorityRepository())
        vm.onStart(); runCurrent()
        vm.load(); vm.load(); runCurrent()
        assertEquals(3, repo.getMineCalls)
        val wait = untilNextRefresh(repo.mine.map { it.scheduledAt })

        advanceTimeBy(wait + 1.seconds); runCurrent()

        // Un solo timer disparó: una recarga más, no tres.
        assertEquals(4, repo.getMineCalls)
        vm.onStop()
    }

    @Test
    fun una_recarga_del_bus_reprograma_sin_duplicar_el_timer() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo, FakeTeamPriorityRepository())
        vm.onStart(); runCurrent()

        bus.emit(RefreshEvent.MY_MATCHES); runCurrent()
        assertEquals(2, repo.getMineCalls)
        val wait = untilNextRefresh(repo.mine.map { it.scheduledAt })

        advanceTimeBy(wait + 1.seconds); runCurrent()

        assertEquals(3, repo.getMineCalls)
        vm.onStop()
    }

    @Test
    fun sin_onStart_las_cargas_no_arman_timer() = runTest {
        val repo = startingSoon()
        val vm = viewModel(repo, FakeTeamPriorityRepository())
        vm.load(); runCurrent()
        val wait = untilNextRefresh(repo.mine.map { it.scheduledAt })

        advanceTimeBy(wait + 10.minutes); runCurrent()

        assertEquals(1, repo.getMineCalls)
    }
}
