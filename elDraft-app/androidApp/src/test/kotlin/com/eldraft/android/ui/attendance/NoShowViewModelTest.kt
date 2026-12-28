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
    private val reportResult: Result<NoShowStatus>,
) : AttendanceRepository {
    val reported = mutableListOf<String>()

    override suspend fun noShowStatus(convocatoryId: String): NoShowStatus = NoShowStatus(canReport = true)

    override suspend fun reportNoShow(convocatoryId: String): NoShowStatus {
        reported += convocatoryId
        return reportResult.getOrThrow()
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

    private fun vm(repo: AttendanceRepository) =
        NoShowViewModel(GetNoShowStatusUseCase(repo), ReportOrganizerNoShowUseCase(repo))

    @Test
    fun cada_convocatoria_tiene_su_propio_estado() = runTest {
        val voted = NoShowStatus(alreadyReported = true, reports = 1)
        val viewModel = vm(FakeNoShowRepository(Result.success(voted)))
        viewModel.load("c1")
        viewModel.load("c2")
        advanceUntilIdle()

        viewModel.report("c1")
        advanceUntilIdle()

        assertEquals(voted, viewModel.stateFor("c1").value.status)
        assertEquals(NoShowStatus(canReport = true), viewModel.stateFor("c2").value.status)
    }

    @Test
    fun un_segundo_toque_mientras_reporta_no_vota_dos_veces() = runTest {
        val repo = FakeNoShowRepository(Result.success(NoShowStatus(alreadyReported = true)))
        val viewModel = vm(repo)

        viewModel.report("c1")
        assertTrue(viewModel.stateFor("c1").value.isReporting)
        viewModel.report("c1")
        advanceUntilIdle()

        assertEquals(listOf("c1"), repo.reported)
        assertFalse(viewModel.stateFor("c1").value.isReporting)
    }

    @Test
    fun si_reportar_falla_conserva_el_estado_y_muestra_el_mensaje_del_backend() = runTest {
        val closed = ApiException(422, """{"message":"Ya pasó el plazo para reportar"}""")
        val viewModel = vm(FakeNoShowRepository(Result.failure(closed)))
        viewModel.load("c1")
        advanceUntilIdle()

        viewModel.report("c1")
        advanceUntilIdle()

        val state = viewModel.stateFor("c1").value
        assertEquals(NoShowStatus(canReport = true), state.status)
        assertEquals("Ya pasó el plazo para reportar", state.error)
        assertFalse(state.isReporting)

        viewModel.load("c1")
        assertNull(viewModel.stateFor("c1").value.error)
    }
}
