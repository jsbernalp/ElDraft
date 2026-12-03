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
import com.eldraft.domain.usecase.devtools.RegisterArrivalWithoutQrUseCase
import com.eldraft.data.models.DevCycleReport
import com.eldraft.data.models.DevQuestsResult
import com.eldraft.data.models.DevWeekReport
import com.eldraft.domain.repository.DevToolsRepository
import kotlinx.coroutines.CompletableDeferred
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

/** Llegada sin QR (perfil de pruebas). [gate] retiene la respuesta para ver el estado "enviando". */
private class FakeArrivalRepository(
    private val result: Result<AttendanceScanResult>,
    private val gate: CompletableDeferred<Unit>? = null,
) : DevToolsRepository {
    val calls = mutableListOf<Pair<String, String?>>()

    override suspend fun registerArrival(convocatoryId: String, playerId: String?): AttendanceScanResult {
        calls += convocatoryId to playerId
        gate?.await()
        return result.getOrThrow()
    }

    override suspend fun runCycle(): DevCycleReport = error("no usado")
    override suspend fun advanceWeeks(weeks: Int): DevWeekReport = error("no usado")
    override suspend fun replaceQuests(playerId: String?, keys: List<String>?): DevQuestsResult = error("no usado")
}

private object UnusedDevTools : DevToolsRepository {
    override suspend fun registerArrival(convocatoryId: String, playerId: String?): AttendanceScanResult = error("no usado")
    override suspend fun runCycle(): DevCycleReport = error("no usado")
    override suspend fun advanceWeeks(weeks: Int): DevWeekReport = error("no usado")
    override suspend fun replaceQuests(playerId: String?, keys: List<String>?): DevQuestsResult = error("no usado")
}

class AttendanceViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun vm(repo: AttendanceRepository, dev: DevToolsRepository = UnusedDevTools) =
        AttendanceViewModel(GenerateAttendanceQrUseCase(repo), ScanAttendanceUseCase(repo), RegisterArrivalWithoutQrUseCase(dev))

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

    @Test
    fun llegada_sin_qr_registra_a_quien_usa_la_app_y_abre_el_resumen() = runTest {
        val gate = CompletableDeferred<Unit>()
        val dev = FakeArrivalRepository(Result.success(AttendanceScanResult(true, "c1", "p1")), gate)
        val viewModel = vm(FakeQrRepository(emptyList()), dev)

        viewModel.registerWithoutQr("c1")
        // Mientras responde: "Validando…" y un segundo toque no repite la llamada.
        assertEquals<ScanUiState>(ScanUiState.Sending, viewModel.scanState.value)
        viewModel.registerWithoutQr("c1")

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf<Pair<String, String?>>("c1" to null), dev.calls)
        assertEquals<ScanUiState>(ScanUiState.Success("c1"), viewModel.scanState.value)
    }

    @Test
    fun llegada_sin_qr_fuera_de_la_ventana_muestra_el_mensaje_del_backend() = runTest {
        val closed = ApiException(
            status = 422,
            body = """{"code":"WINDOW_CLOSED","message":"El QR solo se puede leer desde 2 minutos antes hasta 5 minutos después del inicio del partido"}""",
        )
        val viewModel = vm(FakeQrRepository(emptyList()), FakeArrivalRepository(Result.failure(closed)))

        viewModel.registerWithoutQr("c1")
        advanceUntilIdle()

        assertEquals<ScanUiState>(
            ScanUiState.Error("El QR solo se puede leer desde 2 minutos antes hasta 5 minutos después del inicio del partido"),
            viewModel.scanState.value,
        )
    }
}
