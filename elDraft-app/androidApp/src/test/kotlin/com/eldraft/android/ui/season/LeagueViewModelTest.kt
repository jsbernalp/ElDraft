package com.eldraft.android.ui.season

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.domain.season.LeagueDivision
import com.eldraft.domain.season.LeagueOutcome
import com.eldraft.domain.season.LeagueStatus
import com.eldraft.domain.usecase.season.GetCurrentLeagueUseCase
import com.eldraft.domain.usecase.season.MarkLeagueResultSeenUseCase
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeagueViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun vm(repo: FakeLeagueRepository) =
        LeagueViewModel(GetCurrentLeagueUseCase(repo), MarkLeagueResultSeenUseCase(repo))

    @Test
    fun mientras_carga_isLoading_sin_liga() = runTest {
        val vm = vm(FakeLeagueRepository())

        vm.load()

        assertTrue(vm.state.value.isLoading)
        assertNull(vm.state.value.league)
    }

    @Test
    fun load_publica_la_liga_resuelta_por_shared() = runTest {
        val vm = vm(FakeLeagueRepository(leagueWithResult("stayed")))

        vm.load()
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.isLoading)
        assertNull(s.error)
        assertEquals(LeagueStatus.ACTIVE, s.league?.status)
        assertEquals(LeagueDivision.SILVER, s.league?.division)
    }

    @Test
    fun error_en_la_primera_carga_muestra_el_mensaje_del_backend_sin_liga() = runTest {
        val repo = FakeLeagueRepository(
            failWith = ApiException(status = 500, body = """{"code":"INTERNAL","message":"La liga está descansando"}"""),
        )
        val vm = vm(repo)

        vm.load()
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.isLoading)
        assertNull(s.league)
        assertEquals("La liga está descansando", s.error)
    }

    @Test
    fun error_sin_cuerpo_usa_el_respaldo() = runTest {
        val vm = vm(FakeLeagueRepository(failWith = ApiException(status = 500, body = "")))

        vm.load()
        advanceUntilIdle()

        assertNotNull(vm.state.value.error)
    }

    @Test
    fun error_en_recarga_conserva_la_liga_anterior_y_expone_el_error() = runTest {
        val repo = FakeLeagueRepository(leagueWithResult("stayed"))
        val vm = vm(repo)
        vm.load()
        advanceUntilIdle()

        repo.failWith = ApiException(status = 500, body = """{"code":"INTERNAL","message":"Sin conexión con la liga"}""")
        vm.load()
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.isLoading)
        assertNotNull(s.league)
        assertEquals("Sin conexión con la liga", s.error)
    }

    @Test
    fun recarga_buena_limpia_el_error() = runTest {
        val repo = FakeLeagueRepository(failWith = ApiException(status = 500, body = ""))
        val vm = vm(repo)
        vm.load()
        advanceUntilIdle()

        repo.failWith = null
        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.error)
        assertNotNull(vm.state.value.league)
    }

    @Test
    fun celebra_el_ascenso_no_visto() = runTest {
        val vm = vm(FakeLeagueRepository(leagueWithResult("promoted")))

        vm.load()
        advanceUntilIdle()

        assertEquals(LeagueOutcome.PROMOTED, vm.state.value.celebration?.outcome)
    }

    @Test
    fun celebra_el_descenso_no_visto() = runTest {
        val vm = vm(FakeLeagueRepository(leagueWithResult("demoted")))

        vm.load()
        advanceUntilIdle()

        assertEquals(LeagueOutcome.DEMOTED, vm.state.value.celebration?.outcome)
    }

    @Test
    fun no_celebra_si_se_mantuvo_o_la_semana_fue_nula() = runTest {
        for (outcome in listOf("stayed", "void")) {
            val vm = vm(FakeLeagueRepository(leagueWithResult(outcome)))

            vm.load()
            advanceUntilIdle()

            assertNull(vm.state.value.celebration, outcome)
            assertNotNull(vm.state.value.league?.result, outcome)
        }
    }

    @Test
    fun no_celebra_un_resultado_ya_visto() = runTest {
        for (outcome in listOf("promoted", "demoted")) {
            val vm = vm(FakeLeagueRepository(leagueWithResult(outcome, seen = true)))

            vm.load()
            advanceUntilIdle()

            assertNull(vm.state.value.celebration, outcome)
        }
    }

    @Test
    fun sin_resultado_no_hay_celebracion() = runTest {
        val vm = vm(FakeLeagueRepository())

        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.celebration)
    }

    @Test
    fun dismissCelebration_la_limpia_y_marca_vista_una_sola_vez() = runTest {
        val repo = FakeLeagueRepository(leagueWithResult("promoted", weekStart = "2026-11-23"))
        val vm = vm(repo)
        vm.load()
        advanceUntilIdle()

        vm.dismissCelebration()
        assertNull(vm.state.value.celebration)
        advanceUntilIdle()
        vm.dismissCelebration()
        advanceUntilIdle()

        assertEquals(listOf("2026-11-23"), repo.markSeenCalls)
    }

    @Test
    fun dismissCelebration_sin_celebracion_no_avisa_al_backend() = runTest {
        val repo = FakeLeagueRepository(leagueWithResult("stayed"))
        val vm = vm(repo)
        vm.load()
        advanceUntilIdle()

        vm.dismissCelebration()
        advanceUntilIdle()

        assertTrue(repo.markSeenCalls.isEmpty())
    }

    @Test
    fun la_celebracion_cerrada_no_reaparece_al_recargar_aunque_el_backend_siga_sin_visto() = runTest {
        val repo = FakeLeagueRepository(leagueWithResult("demoted"))
        val vm = vm(repo)
        vm.load()
        advanceUntilIdle()
        vm.dismissCelebration()
        advanceUntilIdle()

        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.celebration)
        assertEquals(1, repo.markSeenCalls.size)
    }

    @Test
    fun una_semana_nueva_si_se_celebra_tras_descartar_la_anterior() = runTest {
        val repo = FakeLeagueRepository(leagueWithResult("promoted", weekStart = "2026-11-23"))
        val vm = vm(repo)
        vm.load()
        advanceUntilIdle()
        vm.dismissCelebration()
        advanceUntilIdle()

        repo.current = leagueWithResult("demoted", weekStart = "2026-11-30")
        vm.load()
        advanceUntilIdle()

        assertEquals("2026-11-30", vm.state.value.celebration?.weekStart)
    }

    @Test
    fun si_falla_al_marcar_vista_no_muestra_error_ni_vuelve_a_celebrar() = runTest {
        val repo = FakeLeagueRepository(
            leagueWithResult("promoted"),
            markSeenFailWith = ApiException(status = 500, body = ""),
        )
        val vm = vm(repo)
        vm.load()
        advanceUntilIdle()

        vm.dismissCelebration()
        advanceUntilIdle()

        assertNull(vm.state.value.error)
        assertNull(vm.state.value.celebration)

        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.celebration)
        assertNull(vm.state.value.error)
        assertEquals(1, repo.markSeenCalls.size)
    }
}
