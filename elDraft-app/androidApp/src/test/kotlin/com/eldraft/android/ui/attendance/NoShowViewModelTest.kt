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
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeNoShowRepository(
    private val status: NoShowStatus = NoShowStatus(),
    private val reported: NoShowStatus = NoShowStatus(alreadyReported = true, reports = 1),
    private val failWith: Exception? = null,
) : AttendanceRepository {
    var statusCalls = 0
    var reportCalls = 0

    override suspend fun noShowStatus(convocatoryId: String): NoShowStatus {
        statusCalls++
        failWith?.let { throw it }
        return status
    }

    override suspend fun reportNoShow(convocatoryId: String): NoShowStatus {
        reportCalls++
        failWith?.let { throw it }
        return reported
    }

    override suspend fun generateQr(convocatoryId: String): AttendanceQr = error("no usado")
    override suspend fun scan(qrCode: String): AttendanceScanResult = error("no usado")
    override suspend fun matchSummary(convocatoryId: String): MatchSummary = error("no usado")
    override suspend fun attendanceList(convocatoryId: String): List<PlayerAttendanceRow> = error("no usado")
    override suspend fun declareAttendance(convocatoryId: String, absentPlayerIds: List<String>): List<PlayerAttendanceRow> =
        error("no usado")
}

class NoShowViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun vm(repo: FakeNoShowRepository) =
        NoShowViewModel(GetNoShowStatusUseCase(repo), ReportOrganizerNoShowUseCase(repo))

    @Test
    fun load_marca_cargando_antes_de_responder() = runTest {
        val vm = vm(FakeNoShowRepository())

        vm.load("c1")

        assertTrue(vm.stateFor("c1").value.isLoading)
    }

    @Test
    fun load_publica_el_estado_del_reporte() = runTest {
        val vm = vm(FakeNoShowRepository(status = NoShowStatus(canReport = true, windowOpen = true, attendees = 8)))

        vm.load("c1")
        advanceUntilIdle()

        val s = vm.stateFor("c1").value
        assertFalse(s.isLoading)
        assertNull(s.error)
        assertEquals(true, s.status?.canReport)
        assertEquals(8, s.status?.attendees)
    }

    @Test
    fun load_con_error_del_backend_muestra_el_mensaje_del_servidor() = runTest {
        val vm = vm(
            FakeNoShowRepository(
                failWith = ApiException(status = 409, body = """{"code":"CONFLICT","message":"La ventana de reporte aún no abre"}"""),
            ),
        )

        vm.load("c1")
        advanceUntilIdle()

        val s = vm.stateFor("c1").value
        assertEquals("La ventana de reporte aún no abre", s.error)
        assertFalse(s.isLoading)
        assertNull(s.status)
    }

    @Test
    fun load_con_id_vacio_falla_sin_llamar_al_repo() = runTest {
        val repo = FakeNoShowRepository()
        val vm = vm(repo)

        vm.load("")
        advanceUntilIdle()

        assertEquals("Convocatoria inválida", vm.stateFor("").value.error)
        assertEquals(0, repo.statusCalls)
    }

    @Test
    fun report_publica_el_estado_actualizado_con_el_voto() = runTest {
        val vm = vm(FakeNoShowRepository(reported = NoShowStatus(alreadyReported = true, reports = 3, consensusReached = true)))

        vm.report("c1")
        advanceUntilIdle()

        val s = vm.stateFor("c1").value
        assertFalse(s.isReporting)
        assertNull(s.error)
        assertTrue(s.status?.alreadyReported == true)
        assertTrue(s.status?.consensusReached == true)
    }

    @Test
    fun mientras_reporta_marca_isReporting_y_un_segundo_toque_no_repite_la_llamada() = runTest {
        val repo = FakeNoShowRepository()
        val vm = vm(repo)

        vm.report("c1")
        assertTrue(vm.stateFor("c1").value.isReporting)
        vm.report("c1")
        advanceUntilIdle()

        assertEquals(1, repo.reportCalls)
    }

    @Test
    fun report_con_error_muestra_el_mensaje_del_servidor_y_libera_el_boton() = runTest {
        val vm = vm(
            FakeNoShowRepository(
                failWith = ApiException(status = 409, body = """{"code":"CONFLICT","message":"Ya reportaste"}"""),
            ),
        )

        vm.report("c1")
        advanceUntilIdle()

        val s = vm.stateFor("c1").value
        assertEquals("Ya reportaste", s.error)
        assertFalse(s.isReporting)
    }

    @Test
    fun el_estado_es_independiente_por_convocatoria() = runTest {
        val vm = vm(FakeNoShowRepository())

        vm.report("c1")
        advanceUntilIdle()

        assertTrue(vm.stateFor("c1").value.status?.alreadyReported == true)
        assertNull(vm.stateFor("c2").value.status)
    }
}
