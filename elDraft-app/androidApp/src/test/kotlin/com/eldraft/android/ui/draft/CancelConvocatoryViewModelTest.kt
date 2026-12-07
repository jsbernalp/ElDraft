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

private class FakeCancelRepository(var failWith: Exception? = null) : ConvocatoryRepository {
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

    @Test
    fun cancel_mientras_espera_marca_isLoading() = runTest {
        val vm = CancelConvocatoryViewModel(CancelConvocatoryUseCase(FakeCancelRepository()))
        vm.cancel("c1", "Lluvia")
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun cancel_exitoso_marca_success_y_envia_motivo() = runTest {
        val repo = FakeCancelRepository()
        val vm = CancelConvocatoryViewModel(CancelConvocatoryUseCase(repo))
        vm.cancel("c1", "Lluvia")
        advanceUntilIdle()
        assertTrue(vm.state.value.success)
        assertNull(vm.state.value.error)
        assertEquals(listOf("c1" to "Lluvia"), repo.cancelled)
    }

    @Test
    fun cancel_con_error_del_backend_muestra_el_mensaje_del_servidor() = runTest {
        val repo = FakeCancelRepository(
            ApiException(403, """{"code":"FORBIDDEN","message":"Solo el organizador puede cancelar"}"""),
        )
        val vm = CancelConvocatoryViewModel(CancelConvocatoryUseCase(repo))
        vm.cancel("c1", "Lluvia")
        advanceUntilIdle()
        assertEquals("Solo el organizador puede cancelar", vm.state.value.error)
        assertFalse(vm.state.value.success)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun cancel_con_error_sin_mensaje_usa_el_respaldo() = runTest {
        val vm = CancelConvocatoryViewModel(
            CancelConvocatoryUseCase(FakeCancelRepository(RuntimeException("HTTP 500: x"))),
        )
        vm.cancel("c1", "Lluvia")
        advanceUntilIdle()
        assertEquals("No se pudo cancelar el partido", vm.state.value.error)
    }

    @Test
    fun reintentar_tras_error_limpia_el_error_previo() = runTest {
        val repo = FakeCancelRepository(RuntimeException("falló"))
        val vm = CancelConvocatoryViewModel(CancelConvocatoryUseCase(repo))
        vm.cancel("c1", "Lluvia")
        advanceUntilIdle()
        repo.failWith = null
        vm.cancel("c1", "Lluvia")
        assertNull(vm.state.value.error)
        advanceUntilIdle()
        assertTrue(vm.state.value.success)
    }

    @Test
    fun clearError_y_resetSuccess_limpian_solo_su_campo() = runTest {
        val repo = FakeCancelRepository(RuntimeException("falló"))
        val vm = CancelConvocatoryViewModel(CancelConvocatoryUseCase(repo))
        vm.cancel("c1", "x")
        advanceUntilIdle()
        vm.clearError()
        assertNull(vm.state.value.error)
        repo.failWith = null
        vm.cancel("c1", "x")
        advanceUntilIdle()
        vm.resetSuccess()
        assertFalse(vm.state.value.success)
    }
}
