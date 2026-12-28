package com.eldraft.android.ui.attendance

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.AttendanceQr
import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.MatchSummary
import com.eldraft.data.models.NoShowStatus
import com.eldraft.data.models.PlayerAttendanceRow
import com.eldraft.domain.repository.AttendanceRepository
import com.eldraft.domain.usecase.attendance.DeclareAttendanceUseCase
import com.eldraft.domain.usecase.attendance.GetAttendanceListUseCase
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakeDeclarationRepository(
    private val list: Result<List<PlayerAttendanceRow>>,
    private val declared: Result<List<PlayerAttendanceRow>> = list,
) : AttendanceRepository {
    val declarations = mutableListOf<List<String>>()

    override suspend fun attendanceList(convocatoryId: String): List<PlayerAttendanceRow> = list.getOrThrow()

    override suspend fun declareAttendance(convocatoryId: String, absentPlayerIds: List<String>): List<PlayerAttendanceRow> {
        declarations += absentPlayerIds
        return declared.getOrThrow()
    }

    override suspend fun generateQr(convocatoryId: String): AttendanceQr = error("no usado")
    override suspend fun scan(qrCode: String): AttendanceScanResult = error("no usado")
    override suspend fun matchSummary(convocatoryId: String): MatchSummary = error("no usado")
    override suspend fun reportNoShow(convocatoryId: String): NoShowStatus = error("no usado")
    override suspend fun noShowStatus(convocatoryId: String): NoShowStatus = error("no usado")
}

private val ROWS = listOf(
    PlayerAttendanceRow(playerId = "p1", name = "Ana", scanned = true),
    PlayerAttendanceRow(playerId = "p2", name = "Beto"),
    PlayerAttendanceRow(playerId = "p3", name = "Caro", markedNoShow = true),
)

class AttendanceDeclarationViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun vm(repo: AttendanceRepository) =
        AttendanceDeclarationViewModel(GetAttendanceListUseCase(repo), DeclareAttendanceUseCase(repo))

    @Test
    fun load_preselecciona_las_ausencias_ya_declaradas() = runTest {
        val viewModel = vm(FakeDeclarationRepository(Result.success(ROWS)))

        viewModel.load("c1")
        assertTrue(viewModel.state.value.isLoading)
        advanceUntilIdle()

        assertEquals(ROWS, viewModel.state.value.rows)
        assertEquals(setOf("p3"), viewModel.state.value.absent)
        assertFalse(viewModel.state.value.isLoading)
    }

    @Test
    fun organizador_marcado_no_show_queda_bloqueado_con_el_mensaje_del_backend() = runTest {
        val forbidden = ApiException(403, """{"code":"FORBIDDEN","message":"Fuiste marcado como no-show"}""")
        val viewModel = vm(FakeDeclarationRepository(Result.failure(forbidden)))

        viewModel.load("c1")
        advanceUntilIdle()

        assertTrue(viewModel.state.value.blocked)
        assertEquals("Fuiste marcado como no-show", viewModel.state.value.error)
    }

    @Test
    fun un_error_que_no_es_403_no_bloquea_al_organizador() = runTest {
        val serverError = ApiException(500, """{"message":"Se cayó la base"}""")
        val viewModel = vm(FakeDeclarationRepository(Result.failure(serverError)))

        viewModel.load("c1")
        advanceUntilIdle()

        assertFalse(viewModel.state.value.blocked)
        assertEquals("Se cayó la base", viewModel.state.value.error)
    }

    @Test
    fun toggle_marca_y_desmarca_pero_ignora_a_quien_escaneo_y_a_desconocidos() = runTest {
        val viewModel = vm(FakeDeclarationRepository(Result.success(ROWS)))
        viewModel.load("c1")
        advanceUntilIdle()

        viewModel.toggleAbsent("p2")
        assertEquals(setOf("p2", "p3"), viewModel.state.value.absent)
        viewModel.toggleAbsent("p3")
        viewModel.toggleAbsent("p1")
        viewModel.toggleAbsent("otro")

        assertEquals(setOf("p2"), viewModel.state.value.absent)
    }

    @Test
    fun save_envia_las_ausencias_una_sola_vez_y_adopta_la_respuesta() = runTest {
        val answer = listOf(PlayerAttendanceRow(playerId = "p2", name = "Beto", markedNoShow = true))
        val repo = FakeDeclarationRepository(Result.success(ROWS), Result.success(answer))
        val viewModel = vm(repo)
        viewModel.load("c1")
        advanceUntilIdle()
        viewModel.toggleAbsent("p2")

        viewModel.save("c1")
        assertTrue(viewModel.state.value.isSaving)
        viewModel.save("c1")
        advanceUntilIdle()

        assertEquals(listOf(listOf("p3", "p2")), repo.declarations)
        assertEquals(answer, viewModel.state.value.rows)
        assertEquals(setOf("p2"), viewModel.state.value.absent)
        assertTrue(viewModel.state.value.saved)
        assertFalse(viewModel.state.value.isSaving)
    }

    @Test
    fun si_guardar_falla_conserva_la_seleccion_y_muestra_el_error() = runTest {
        val closed = ApiException(422, """{"message":"El plazo para declarar ya cerró"}""")
        val viewModel = vm(FakeDeclarationRepository(Result.success(ROWS), Result.failure(closed)))
        viewModel.load("c1")
        advanceUntilIdle()
        viewModel.toggleAbsent("p2")

        viewModel.save("c1")
        advanceUntilIdle()

        assertEquals(setOf("p2", "p3"), viewModel.state.value.absent)
        assertFalse(viewModel.state.value.saved)
        assertFalse(viewModel.state.value.isSaving)
        assertEquals("El plazo para declarar ya cerró", viewModel.state.value.error)
    }
}
