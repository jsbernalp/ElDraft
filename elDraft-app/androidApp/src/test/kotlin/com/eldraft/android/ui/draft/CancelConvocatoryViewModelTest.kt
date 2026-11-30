package com.eldraft.android.ui.draft

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.Convocatory
import com.eldraft.data.models.CreateConvocatoryRequest
import com.eldraft.data.models.MapEvent
import com.eldraft.domain.repository.ConvocatoryRepository
import com.eldraft.domain.usecase.convocatory.CancelConvocatoryUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeCancelConvocatoryRepository(
    private val failWith: Exception? = null,
) : ConvocatoryRepository {
    val cancelled = mutableListOf<Pair<String, String>>()

    override suspend fun cancel(id: String, reason: String) {
        failWith?.let { throw it }
        cancelled += id to reason
    }

    override suspend fun create(request: CreateConvocatoryRequest): Convocatory = error("no usado")
    override suspend fun getNearby(lat: Double, lng: Double, radius: Double): List<Convocatory> = error("no usado")
    override suspend fun getMine(): List<Convocatory> = error("no usado")
    override suspend fun getById(id: String): Convocatory = error("no usado")
    override fun observeMapEvents(lat: Double, lng: Double, radius: Double, userId: String?): Flow<MapEvent> =
        error("no usado")
}

class CancelConvocatoryViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun viewModel(repo: FakeCancelConvocatoryRepository) =
        CancelConvocatoryViewModel(CancelConvocatoryUseCase(repo))

    @Test
    fun cancel_marca_cargando_antes_de_responder() = runTest {
        val vm = viewModel(FakeCancelConvocatoryRepository())

        vm.cancel("c1", "Lluvia")

        assertTrue(vm.state.value.isLoading)
        assertFalse(vm.state.value.success)
    }

    @Test
    fun cancel_exitoso_envia_id_y_motivo_y_marca_exito() = runTest {
        val repo = FakeCancelConvocatoryRepository()
        val vm = viewModel(repo)

        vm.cancel("c1", "Lluvia")
        advanceUntilIdle()

        assertEquals(listOf("c1" to "Lluvia"), repo.cancelled)
        assertTrue(vm.state.value.success)
        assertFalse(vm.state.value.isLoading)
        assertNull(vm.state.value.error)
    }

    @Test
    fun cancel_con_error_del_backend_muestra_el_mensaje_del_servidor() = runTest {
        val repo = FakeCancelConvocatoryRepository(
            failWith = ApiException(status = 403, body = """{"code":"FORBIDDEN","message":"No eres el organizador"}"""),
        )
        val vm = viewModel(repo)

        vm.cancel("c1", "Lluvia")
        advanceUntilIdle()

        assertEquals("No eres el organizador", vm.state.value.error)
        assertFalse(vm.state.value.success)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun cancel_con_error_generico_publica_el_mensaje_de_la_excepcion() = runTest {
        val vm = viewModel(FakeCancelConvocatoryRepository(failWith = RuntimeException("boom")))

        vm.cancel("c1", "Lluvia")
        advanceUntilIdle()

        assertEquals("boom", vm.state.value.error)
    }

    @Test
    fun reintentar_tras_un_error_limpia_el_error_previo() = runTest {
        val vm = viewModel(FakeCancelConvocatoryRepository(failWith = RuntimeException("boom")))
        vm.cancel("c1", "Lluvia")
        advanceUntilIdle()

        vm.cancel("c1", "Lluvia")

        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.isLoading)
    }

    @Test
    fun clearError_y_resetSuccess_reinician_solo_su_flag() = runTest {
        val failing = viewModel(FakeCancelConvocatoryRepository(failWith = RuntimeException("boom")))
        failing.cancel("c1", "Lluvia")
        advanceUntilIdle()
        failing.clearError()
        assertNull(failing.state.value.error)

        val ok = viewModel(FakeCancelConvocatoryRepository())
        ok.cancel("c1", "Lluvia")
        advanceUntilIdle()
        ok.resetSuccess()
        assertFalse(ok.state.value.success)
    }
}
