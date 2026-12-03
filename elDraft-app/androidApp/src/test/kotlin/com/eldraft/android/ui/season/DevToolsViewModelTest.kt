package com.eldraft.android.ui.season

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.DevCycleReport
import com.eldraft.data.models.DevQuestsResult
import com.eldraft.data.models.DevWeekReport
import com.eldraft.data.models.GameRulesDto
import com.eldraft.data.models.Quest
import com.eldraft.domain.repository.DevToolsRepository
import com.eldraft.domain.repository.RulesRepository
import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.usecase.devtools.AdvanceWeekUseCase
import com.eldraft.domain.usecase.devtools.RerollQuestsUseCase
import com.eldraft.domain.usecase.devtools.RunGamificationCycleUseCase
import com.eldraft.domain.usecase.rules.SyncGameRulesUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val CYCLE = DevCycleReport(pointsSettled = 1, badgesEvaluated = 1)

/**
 * Responde según lo configurado. [gate], si está, retiene la respuesta hasta que el
 * test lo complete: así se ve el estado "corriendo".
 */
private class FakeDevToolsRepository(
    var failure: Exception? = null,
    val gate: CompletableDeferred<Unit>? = null,
) : DevToolsRepository {
    var cycles = 0
    var advancedWeeks = mutableListOf<Int>()
    var questCalls = mutableListOf<List<String>?>()

    private suspend fun respond() {
        gate?.await()
        failure?.let { throw it }
    }

    override suspend fun runCycle(): DevCycleReport {
        cycles++
        respond()
        return CYCLE
    }

    override suspend fun advanceWeeks(weeks: Int): DevWeekReport {
        advancedWeeks += weeks
        respond()
        return DevWeekReport(weeks = weeks, currentWeekStart = "2026-11-30", shiftedRows = 10, cycle = DevCycleReport(weeksClosed = 1))
    }

    override suspend fun replaceQuests(playerId: String?, keys: List<String>?): DevQuestsResult {
        questCalls += keys
        respond()
        return DevQuestsResult(
            playerId = "p1",
            weekStart = "2026-11-30",
            quests = listOf(Quest("easy", "early_1", 1), Quest("medium", "fair_play_1", 1), Quest("hard", "new_venue_2", 2)),
        )
    }

    override suspend fun registerArrival(convocatoryId: String, playerId: String?): AttendanceScanResult =
        error("no usado")
}

private object TestingRulesRepository : RulesRepository {
    override suspend fun fetchRules() = GameRulesDto(profile = "testing")
}

class DevToolsViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() {
        main.start()
        ActiveGameRules.reset()
    }

    @AfterTest fun tearDown() {
        ActiveGameRules.reset()
        main.stop()
    }

    private fun vm(repo: DevToolsRepository) = DevToolsViewModel(
        RunGamificationCycleUseCase(repo),
        AdvanceWeekUseCase(repo),
        RerollQuestsUseCase(repo),
    )

    @Test
    fun mientras_corre_el_ciclo_bloquea_todos_los_botones_y_no_lanza_otra_accion() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repo = FakeDevToolsRepository(gate = gate)
        val viewModel = vm(repo)

        viewModel.runCycle()
        advanceUntilIdle()
        assertEquals(DevAction.RUN_CYCLE, viewModel.state.value.running)
        assertTrue(viewModel.state.value.isBusy)

        // Otro toque mientras corre: se ignora.
        viewModel.advanceWeek()
        advanceUntilIdle()
        assertTrue(repo.advancedWeeks.isEmpty())

        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.state.value.isBusy)
        assertEquals(1, repo.cycles)
    }

    @Test
    fun el_ciclo_con_exito_publica_el_reporte_y_avisa_una_sola_vez() = runTest {
        val viewModel = vm(FakeDevToolsRepository())

        viewModel.runCycle()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(DevResult.Cycle(CYCLE), state.result)
        assertNull(state.error)
        assertEquals(1, state.finished)
        assertNull(state.running)
    }

    @Test
    fun pasar_semana_pide_exactamente_una_semana_y_publica_el_reporte() = runTest {
        val repo = FakeDevToolsRepository()
        val viewModel = vm(repo)

        viewModel.advanceWeek()
        advanceUntilIdle()

        assertEquals(listOf(1), repo.advancedWeeks)
        val result = assertIs<DevResult.Week>(viewModel.state.value.result)
        assertEquals(1, result.report.cycle.weeksClosed)
        assertEquals(1, viewModel.state.value.finished)
    }

    @Test
    fun sortear_retos_no_envia_claves_y_elegirlos_envia_las_tres() = runTest {
        val repo = FakeDevToolsRepository()
        val viewModel = vm(repo)

        viewModel.rerollQuests()
        advanceUntilIdle()
        viewModel.rerollQuests(listOf("early_1", "fair_play_1", "new_venue_2"))
        advanceUntilIdle()

        assertEquals(listOf(null, listOf("early_1", "fair_play_1", "new_venue_2")), repo.questCalls)
        val result = assertIs<DevResult.Quests>(viewModel.state.value.result)
        assertEquals(3, result.result.quests.size)
        assertEquals(2, viewModel.state.value.finished)
    }

    @Test
    fun retos_invalidos_se_rechazan_sin_llamar_al_backend() = runTest {
        val repo = FakeDevToolsRepository()
        val viewModel = vm(repo)

        // Dos de la misma familia (play): shared lo rechaza antes de la red.
        viewModel.rerollQuests(listOf("play_1", "play_2", "early_2"))
        advanceUntilIdle()

        assertTrue(repo.questCalls.isEmpty())
        assertEquals(
            "Elige 3 retos: uno fácil, uno medio y uno difícil, de familias distintas",
            viewModel.state.value.error,
        )
    }

    @Test
    fun un_error_del_backend_muestra_su_mensaje_y_limpia_el_resultado_anterior() = runTest {
        val repo = FakeDevToolsRepository()
        val viewModel = vm(repo)
        viewModel.runCycle()
        advanceUntilIdle()

        repo.failure = ApiException(
            status = 400,
            body = """{"code":"BAD_REQUEST","message":"weeks debe estar entre 1 y 8"}""",
        )
        viewModel.advanceWeek()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals("weeks debe estar entre 1 y 8", state.error)
        assertNull(state.result)
        assertNull(state.running)
        assertEquals(2, state.finished)
    }

    @Test
    fun si_el_backend_ya_no_esta_en_pruebas_lo_explica_y_vuelve_a_produccion() = runTest {
        // Las reglas estaban en pruebas…
        SyncGameRulesUseCase(TestingRulesRepository).invoke()
        assertTrue(ActiveGameRules.isTesting)
        // …y el backend se reinició sin el perfil: /dev/* ya no existe (404 sin código).
        val viewModel = vm(FakeDevToolsRepository(failure = ApiException(status = 404, body = "")))

        viewModel.runCycle()
        advanceUntilIdle()

        assertEquals(
            "El backend ya no está en perfil de pruebas. Reinícialo con -PtestProfile.",
            viewModel.state.value.error,
        )
        // La franja y la tarjeta desaparecen solas.
        assertFalse(ActiveGameRules.isTesting)
    }
}
