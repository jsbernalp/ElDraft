package com.eldraft.android.ui.attendance

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.AttendanceQr
import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.MatchSummary
import com.eldraft.data.models.NoShowStatus
import com.eldraft.data.models.PlayerAttendanceRow
import com.eldraft.domain.repository.AttendanceRepository
import com.eldraft.domain.usecase.attendance.GetNoShowStatusUseCase
import com.eldraft.domain.usecase.attendance.ReportOrganizerNoShowUseCase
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

private class FakeNoShowRepository(
    var status: NoShowStatus = NoShowStatus(canReport = true, windowOpen = true),
    var reported: NoShowStatus = NoShowStatus(alreadyReported = true, reports = 1),
    var failStatusWith: Exception? = null,
    var failReportWith: Exception? = null,
) : AttendanceRepository {
    var reportCalls = 0

    override suspend fun noShowStatus(convocatoryId: String): NoShowStatus {
        failStatusWith?.let { throw it }
        return status
    }

    override suspend fun reportNoShow(convocatoryId: String): NoShowStatus {
        reportCalls++
        failReportWith?.let { throw it }
        return reported
    }

    override suspend fun generateQr(convocatoryId: String): AttendanceQr = error("no usado")
    override suspend fun scan(qrCode: String): AttendanceScanResult = error("no usado")
    override suspend fun matchSummary(convocatoryId: String): MatchSummary = error("no usado")
    override suspend fun attendanceList(convocatoryId: String): List<PlayerAttendanceRow> = error("no usado")
    override suspend fun declareAttendance(
        convocatoryId: String,
        absentPlayerIds: List<String>,
    ): List<PlayerAttendanceRow> = error("no usado")
}

class NoShowViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun vm(repo: FakeNoShowRepository) =
        NoShowViewModel(GetNoShowStatusUseCase(repo), ReportOrganizerNoShowUseCase(repo))

    @Test
    fun load_mientras_espera_marca_isLoading() = runTest {
        val vm = vm(FakeNoShowRepository())
        vm.load("c1")
        assertTrue(vm.stateFor("c1").value.isLoading)
        advanceUntilIdle()
        assertFalse(vm.stateFor("c1").value.isLoading)
    }

    @Test
    fun load_publica_el_estado_del_reporte() = runTest {
        val vm = vm(FakeNoShowRepository(status = NoShowStatus(canReport = true, windowOpen = true, attendees = 5)))
        vm.load("c1")
        advanceUntilIdle()
        val status = assertNotNull(vm.stateFor("c1").value.status)
        assertTrue(status.canReport)
        assertEquals(5, status.attendees)
    }

    @Test
    fun load_con_error_del_backend_muestra_el_mensaje_del_servidor() = runTest {
        val vm = vm(
            FakeNoShowRepository(
                failStatusWith = ApiException(403, """{"code":"FORBIDDEN","message":"No participas en este partido"}"""),
            ),
        )
        vm.load("c1")
        advanceUntilIdle()
        assertEquals("No participas en este partido", vm.stateFor("c1").value.error)
        assertFalse(vm.stateFor("c1").value.isLoading)
    }

    @Test
    fun load_con_error_sin_mensaje_usa_el_respaldo() = runTest {
        val vm = vm(FakeNoShowRepository(failStatusWith = RuntimeException("HTTP 500: x")))
        vm.load("c1")
        advanceUntilIdle()
        assertEquals("No se pudo cargar el estado", vm.stateFor("c1").value.error)
    }

    @Test
    fun load_con_id_vacio_publica_error_de_validacion() = runTest {
        val vm = vm(FakeNoShowRepository())
        vm.load(" ")
        advanceUntilIdle()
        assertEquals("Convocatoria inválida", vm.stateFor(" ").value.error)
    }

    @Test
    fun report_publica_el_estado_devuelto_y_libera_el_flag() = runTest {
        val vm = vm(FakeNoShowRepository())
        vm.report("c1")
        assertTrue(vm.stateFor("c1").value.isReporting)
        advanceUntilIdle()
        val s = vm.stateFor("c1").value
        assertFalse(s.isReporting)
        assertTrue(assertNotNull(s.status).alreadyReported)
        assertNull(s.error)
    }

    @Test
    fun report_mientras_reporta_ignora_el_segundo_toque() = runTest {
        val repo = FakeNoShowRepository()
        val vm = vm(repo)
        vm.report("c1")
        vm.report("c1")
        advanceUntilIdle()
        assertEquals(1, repo.reportCalls)
    }

    @Test
    fun report_con_error_del_backend_muestra_el_mensaje_del_servidor() = runTest {
        val vm = vm(
            FakeNoShowRepository(
                failReportWith = ApiException(409, """{"code":"CONFLICT","message":"Ya reportaste este partido"}"""),
            ),
        )
        vm.report("c1")
        advanceUntilIdle()
        val s = vm.stateFor("c1").value
        assertEquals("Ya reportaste este partido", s.error)
        assertFalse(s.isReporting)
    }

    @Test
    fun report_con_error_sin_mensaje_usa_el_respaldo_y_permite_reintentar() = runTest {
        val repo = FakeNoShowRepository(failReportWith = RuntimeException("HTTP 500: x"))
        val vm = vm(repo)
        vm.report("c1")
        advanceUntilIdle()
        assertEquals("No se pudo reportar", vm.stateFor("c1").value.error)
        repo.failReportWith = null
        vm.report("c1")
        advanceUntilIdle()
        assertNull(vm.stateFor("c1").value.error)
        assertEquals(2, repo.reportCalls)
    }

    @Test
    fun el_estado_de_una_convocatoria_no_contamina_a_otra() = runTest {
        val vm = vm(FakeNoShowRepository())
        vm.report("c1")
        advanceUntilIdle()
        assertNull(vm.stateFor("c2").value.status)
    }
}
