package com.eldraft.android.ui.rules

import com.eldraft.android.MainDispatcherRule
import com.eldraft.data.models.GameRulesDto
import com.eldraft.domain.repository.RulesRepository
import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.GameRules
import com.eldraft.domain.usecase.rules.ObserveGameRulesUseCase
import com.eldraft.domain.usecase.rules.SyncGameRulesUseCase
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val TESTING_DTO = GameRulesDto(
    profile = "testing",
    createMinLeadMinutes = 2,
    scanOpensBeforeMinutes = 2,
    scanClosesAfterMinutes = 5,
    matchEndMinutes = 5,
    noShowOpensAfterMinutes = 1,
    teamWindowOptionsMinutes = listOf(1, 2, 5, 10),
    teamWindowMinLeadMinutes = 2,
    minAttendees = 1,
)

/** Devuelve las respuestas en orden (una por sync); agotadas, repite la última. */
private class FakeRulesRepository(private val responses: List<Result<GameRulesDto>>) : RulesRepository {
    var calls = 0

    override suspend fun fetchRules(): GameRulesDto =
        responses[minOf(calls++, responses.lastIndex)].getOrThrow()
}

class AppRulesViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() {
        main.start()
        ActiveGameRules.reset()
    }

    @AfterTest fun tearDown() {
        ActiveGameRules.reset()
        main.stop()
    }

    private fun vm(repo: RulesRepository) = AppRulesViewModel(SyncGameRulesUseCase(repo), ObserveGameRulesUseCase())

    @Test
    fun arranca_con_las_reglas_de_produccion_antes_de_sincronizar() {
        val viewModel = vm(FakeRulesRepository(listOf(Result.success(TESTING_DTO))))

        assertEquals(GameRules.PRODUCTION, viewModel.rules.value)
    }

    @Test
    fun al_volver_al_frente_pide_las_reglas_y_publica_el_perfil_de_pruebas() = runTest {
        val repo = FakeRulesRepository(listOf(Result.success(TESTING_DTO)))
        val viewModel = vm(repo)

        viewModel.onStart()
        advanceUntilIdle()

        assertEquals(1, repo.calls)
        assertTrue(viewModel.rules.value.isTesting)
        assertEquals(5, viewModel.rules.value.matchEndMinutes)
        assertEquals(listOf(1, 2, 5, 10), viewModel.rules.value.teamWindowOptionsMinutes)
    }

    @Test
    fun cada_vuelta_al_frente_vuelve_a_sincronizar_y_sigue_al_backend_reiniciado_en_produccion() = runTest {
        val repo = FakeRulesRepository(
            listOf(Result.success(TESTING_DTO), Result.success(GameRulesDto(profile = "production"))),
        )
        val viewModel = vm(repo)

        viewModel.onStart()
        advanceUntilIdle()
        assertTrue(viewModel.rules.value.isTesting)

        viewModel.onStart()
        advanceUntilIdle()

        assertEquals(2, repo.calls)
        assertEquals(GameRules.PRODUCTION, viewModel.rules.value)
    }

    @Test
    fun sin_red_conserva_las_reglas_vigentes_sin_romper() = runTest {
        val repo = FakeRulesRepository(
            listOf(Result.success(TESTING_DTO), Result.failure(IllegalStateException("sin red"))),
        )
        val viewModel = vm(repo)
        viewModel.onStart()
        advanceUntilIdle()

        viewModel.onStart()
        advanceUntilIdle()

        assertEquals(2, repo.calls)
        assertTrue(viewModel.rules.value.isTesting)
    }

    @Test
    fun un_backend_viejo_sin_reglas_deja_produccion() = runTest {
        val repo = FakeRulesRepository(listOf(Result.failure(IllegalStateException("HTTP 404"))))
        val viewModel = vm(repo)

        viewModel.onStart()
        advanceUntilIdle()

        assertFalse(viewModel.rules.value.isTesting)
        assertEquals(GameRules.PRODUCTION, viewModel.rules.value)
    }
}
