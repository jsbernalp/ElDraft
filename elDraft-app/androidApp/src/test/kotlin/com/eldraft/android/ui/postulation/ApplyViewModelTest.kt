package com.eldraft.android.ui.postulation

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.ApprovalOutcome
import com.eldraft.data.models.MyPostulation
import com.eldraft.data.models.Postulation
import com.eldraft.domain.repository.PostulationRepository
import com.eldraft.domain.usecase.postulation.ApplyToConvocatoryUseCase
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private class FakeApplyRepository(private val failure: Exception? = null) : PostulationRepository {
    val applications = mutableListOf<Pair<String, String>>()

    override suspend fun apply(convocatoryId: String, position: String): Postulation {
        applications += convocatoryId to position
        failure?.let { throw it }
        return Postulation(id = "x1", convocatoryId = convocatoryId, playerId = "p1", position = position)
    }

    override suspend fun getMine(): List<MyPostulation> = error("no usado")
    override suspend fun getApplicants(convocatoryId: String): List<Postulation> = error("no usado")
    override suspend fun approve(postulationId: String): ApprovalOutcome = error("no usado")
    override suspend fun reject(postulationId: String): Postulation = error("no usado")
    override suspend fun withdraw(postulationId: String) = error("no usado")
}

class ApplyViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun vm(repo: PostulationRepository) = ApplyViewModel(ApplyToConvocatoryUseCase(repo))

    @Test
    fun un_segundo_toque_mientras_envia_no_repite_la_postulacion() = runTest {
        val repo = FakeApplyRepository()
        val viewModel = vm(repo)

        viewModel.apply("c1", "Arquero")
        assertEquals<ApplyUiState>(ApplyUiState.Sending, viewModel.state.value)
        viewModel.apply("c1", "Arquero")
        advanceUntilIdle()

        assertEquals(listOf("c1" to "Arquero"), repo.applications)
        assertEquals<ApplyUiState>(ApplyUiState.Applied, viewModel.state.value)
    }

    @Test
    fun el_rechazo_muestra_el_mensaje_del_backend_y_reset_vuelve_al_inicio() = runTest {
        val conflict = ApiException(409, """{"message":"Ya te postulaste a este partido"}""")
        val viewModel = vm(FakeApplyRepository(conflict))

        viewModel.apply("c1", "Arquero")
        advanceUntilIdle()
        assertEquals<ApplyUiState>(ApplyUiState.Error("Ya te postulaste a este partido"), viewModel.state.value)

        viewModel.reset()
        assertEquals<ApplyUiState>(ApplyUiState.Idle, viewModel.state.value)
    }
}
