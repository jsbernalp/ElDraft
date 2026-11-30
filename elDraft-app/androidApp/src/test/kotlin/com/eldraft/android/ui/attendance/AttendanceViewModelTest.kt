package com.eldraft.android.ui.attendance

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.AttendanceQr
import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.MatchSummary
import com.eldraft.data.models.NoShowStatus
import com.eldraft.data.models.PlayerAttendanceRow
import com.eldraft.domain.repository.AttendanceRepository
import com.eldraft.domain.usecase.attendance.GenerateAttendanceQrUseCase
import com.eldraft.domain.usecase.attendance.ScanAttendanceUseCase
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val WINDOW_CLOSED = ApiException(
    status = 422,
    body = """{"code":"WINDOW_CLOSED","message":"El QR solo está disponible cerca de la hora del partido"}""",
)

/**
 * Devuelve las respuestas de [responses] en orden (una por llamada a generateQr).
 * Agotadas, falla: así la renovación automática no queda girando sin fin en el test.
 */
private class FakeQrRepository(private val responses: List<Result<AttendanceQr>>) : AttendanceRepository {
    var calls = 0

    override suspend fun generateQr(convocatoryId: String): AttendanceQr =
        (responses.getOrNull(calls++) ?: Result.failure(IllegalStateException("sin más respuestas"))).getOrThrow()

    override suspend fun scan(qrCode: String): AttendanceScanResult = error("no usado")
    override suspend fun matchSummary(convocatoryId: String): MatchSummary = error("no usado")
    override suspend fun reportNoShow(convocatoryId: String): NoShowStatus = error("no usado")
    override suspend fun noShowStatus(convocatoryId: String): NoShowStatus = error("no usado")
    override suspend fun attendanceList(convocatoryId: String): List<PlayerAttendanceRow> = error("no usado")
    override suspend fun declareAttendance(convocatoryId: String, absentPlayerIds: List<String>): List<PlayerAttendanceRow> =
        error("no usado")
}

class AttendanceViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun vm(repo: AttendanceRepository) =
        AttendanceViewModel(GenerateAttendanceQrUseCase(repo), ScanAttendanceUseCase(repo))

    @Test
    fun loadQr_publica_el_codigo_y_la_cuenta_regresiva() = runTest {
        val viewModel = vm(FakeQrRepository(listOf(Result.success(AttendanceQr("qr-1", 30)))))

        viewModel.loadQr("c1")
        runCurrent()

        val state = viewModel.qrState.value
        assertEquals("qr-1", state.qrCode)
        assertEquals(30, state.secondsLeft)
        assertNull(state.error)
    }

    @Test
    fun si_la_renovacion_falla_descarta_el_qr_vencido_y_publica_el_error_del_backend() = runTest {
        val repo = FakeQrRepository(
            listOf(Result.success(AttendanceQr("qr-1", 2)), Result.failure(WINDOW_CLOSED)),
        )
        val viewModel = vm(repo)

        viewModel.loadQr("c1")
        advanceUntilIdle()

        val state = viewModel.qrState.value
        assertEquals(2, repo.calls)
        // Sin qrCode la pantalla no muestra "Expira en 00:00 · Se renueva…" junto al error.
        assertNull(state.qrCode)
        assertEquals(0, state.secondsLeft)
        assertFalse(state.isLoading)
        assertEquals("El QR solo está disponible cerca de la hora del partido", state.error)
    }

    @Test
    fun reintentar_tras_el_error_vuelve_a_pedir_el_qr_y_limpia_el_error() = runTest {
        val repo = FakeQrRepository(
            listOf(Result.failure(WINDOW_CLOSED), Result.success(AttendanceQr("qr-2", 30))),
        )
        val viewModel = vm(repo)
        viewModel.loadQr("c1")
        advanceUntilIdle()
        assertEquals("El QR solo está disponible cerca de la hora del partido", viewModel.qrState.value.error)

        viewModel.loadQr("c1")
        // Mientras carga: sin error y en estado de carga (la pantalla muestra el spinner).
        assertNull(viewModel.qrState.value.error)
        assertTrue(viewModel.qrState.value.isLoading)

        runCurrent()
        advanceTimeBy(1_000)
        assertEquals("qr-2", viewModel.qrState.value.qrCode)
        assertNull(viewModel.qrState.value.error)
    }
}
