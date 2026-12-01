package com.eldraft.android.ui.attendance

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.AttendanceQr
import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.MatchPointLine
import com.eldraft.data.models.MatchPoints
import com.eldraft.data.models.MatchSummary
import com.eldraft.data.models.NoShowStatus
import com.eldraft.data.models.PlayerAttendanceRow
import com.eldraft.data.models.SeasonStreak
import com.eldraft.domain.match.Arrival
import com.eldraft.domain.profile.CromoTier
import com.eldraft.domain.repository.AttendanceRepository
import com.eldraft.domain.season.MatchPointsStatus
import com.eldraft.domain.season.PointReason
import com.eldraft.domain.season.StreakStatus
import com.eldraft.domain.usecase.attendance.GetMatchSummaryUseCase
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeAttendanceRepository(
    private val summary: MatchSummary? = null,
    private val failWith: Exception? = null,
) : AttendanceRepository {
    var calls = 0

    override suspend fun matchSummary(convocatoryId: String): MatchSummary {
        calls++
        failWith?.let { throw it }
        return summary ?: error("sin resumen")
    }

    override suspend fun generateQr(convocatoryId: String): AttendanceQr = error("no usado")
    override suspend fun scan(qrCode: String): AttendanceScanResult = error("no usado")
    override suspend fun reportNoShow(convocatoryId: String): NoShowStatus = error("no usado")
    override suspend fun noShowStatus(convocatoryId: String): NoShowStatus = error("no usado")
    override suspend fun attendanceList(convocatoryId: String): List<PlayerAttendanceRow> = error("no usado")
    override suspend fun declareAttendance(convocatoryId: String, absentPlayerIds: List<String>): List<PlayerAttendanceRow> =
        error("no usado")
}

class MatchSummaryViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun resumen(
        minutes: Int? = 8,
        total: Int? = 20,
        pct: Double? = 90.0,
        points: MatchPoints? = null,
        streak: SeasonStreak? = null,
    ) = MatchSummary(
        convocatoryId = "c1",
        validated = true,
        scannedAt = "2026-06-10T18:52:00",
        scheduledAt = "2026-06-10T19:00:00",
        minutesBeforeStart = minutes,
        format = "Fútbol 7",
        totalMatches = total,
        attendancePct = pct,
        points = points,
        streak = streak,
    )

    @Test
    fun load_marca_cargando_antes_de_responder() = runTest {
        val vm = MatchSummaryViewModel(GetMatchSummaryUseCase(FakeAttendanceRepository(summary = resumen())))

        vm.load("c1")

        assertTrue(vm.state.value.isLoading)
    }

    @Test
    fun load_publica_el_resumen_con_la_llegada_y_el_avance_de_nivel() = runTest {
        val vm = MatchSummaryViewModel(GetMatchSummaryUseCase(FakeAttendanceRepository(summary = resumen())))

        vm.load("c1")
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.isLoading)
        assertNull(s.error)
        assertEquals("c1", s.summary?.convocatoryId)
        assertEquals(Arrival.EARLY, s.arrival)
        assertEquals(CromoTier.TITULAR, s.tierProgress?.current)
        assertEquals(CromoTier.CRACK, s.tierProgress?.next)
        assertEquals(20, s.tierProgress?.matchesLeft)
    }

    @Test
    fun llegar_tarde_se_publica_como_tarde() = runTest {
        val vm = MatchSummaryViewModel(GetMatchSummaryUseCase(FakeAttendanceRepository(summary = resumen(minutes = -5))))

        vm.load("c1")
        advanceUntilIdle()

        assertEquals(Arrival.LATE, vm.state.value.arrival)
    }

    @Test
    fun sin_partidos_ni_asistencia_no_hay_avance_de_nivel() = runTest {
        val vm = MatchSummaryViewModel(
            GetMatchSummaryUseCase(FakeAttendanceRepository(summary = resumen(minutes = null, total = null, pct = null))),
        )

        vm.load("c1")
        advanceUntilIdle()

        assertNull(vm.state.value.arrival)
        assertNull(vm.state.value.tierProgress)
    }

    @Test
    fun no_escaneado_muestra_el_mensaje_del_servidor() = runTest {
        val repo = FakeAttendanceRepository(
            failWith = ApiException(status = 404, body = """{"code":"NOT_FOUND","message":"Aún no registras tu asistencia"}"""),
        )
        val vm = MatchSummaryViewModel(GetMatchSummaryUseCase(repo))

        vm.load("c1")
        advanceUntilIdle()

        assertEquals("Aún no registras tu asistencia", vm.state.value.error)
        assertFalse(vm.state.value.isLoading)
        assertNull(vm.state.value.summary)
    }

    @Test
    fun resumen_ajeno_403_sin_cuerpo_usa_el_mensaje_generico_y_no_crashea() = runTest {
        val repo = FakeAttendanceRepository(failWith = ApiException(status = 403, body = ""))
        val vm = MatchSummaryViewModel(GetMatchSummaryUseCase(repo))

        vm.load("c1")
        advanceUntilIdle()

        assertEquals("No tienes permiso para esta acción.", vm.state.value.error)
    }

    @Test
    fun id_vacio_falla_sin_llamar_al_repo() = runTest {
        val repo = FakeAttendanceRepository(summary = resumen())
        val vm = MatchSummaryViewModel(GetMatchSummaryUseCase(repo))

        vm.load("")
        advanceUntilIdle()

        assertEquals("Convocatoria inválida", vm.state.value.error)
        assertEquals(0, repo.calls)
    }

    @Test
    fun puntos_pendientes_exponen_proyeccion() = runTest {
        val points = MatchPoints(
            status = "pending",
            lines = listOf(MatchPointLine("attendance", 20), MatchPointLine("early_arrival", 10)),
            validatedCount = 3,
            minAttendees = 5,
        )
        val vm = MatchSummaryViewModel(GetMatchSummaryUseCase(FakeAttendanceRepository(summary = resumen(points = points))))

        vm.load("c1")
        advanceUntilIdle()

        val p = vm.state.value.points
        assertEquals(MatchPointsStatus.PENDING, p?.status)
        assertTrue(p?.isProjection == true)
        assertEquals(30, p?.total)
        assertEquals(listOf(PointReason.ATTENDANCE, PointReason.EARLY_ARRIVAL), p?.lines?.map { it.reason })
        // "Van 3 de 5": el mínimo sale del backend, no de un 4 fijo.
        assertEquals(3, p?.validatedCount)
        assertEquals(5, p?.minAttendees)
        assertEquals(2, p?.missingAttendees)
        assertTrue(p?.needsMorePlayers == true)
    }

    @Test
    fun sin_puntos_no_hay_bloque() = runTest {
        val vm = MatchSummaryViewModel(GetMatchSummaryUseCase(FakeAttendanceRepository(summary = resumen())))

        vm.load("c1")
        advanceUntilIdle()

        assertNull(vm.state.value.points)
        // Sin ficha de jugador el backend no manda racha: tampoco hay fila de racha.
        assertNull(vm.state.value.streak)
    }

    @Test
    fun racha_asegurada() = runTest {
        val streak = SeasonStreak(current = 4, best = 4, freezes = 1, maxFreezes = 2, weeksPerFreeze = 4, thisWeekPlayed = true)
        val vm = MatchSummaryViewModel(GetMatchSummaryUseCase(FakeAttendanceRepository(summary = resumen(streak = streak))))

        vm.load("c1")
        advanceUntilIdle()

        val s = vm.state.value.streak
        assertEquals(StreakStatus.SECURED, s?.status)
        assertEquals(5, s?.streak)
        assertEquals(5, s?.best)
        // En el resumen no hay fechas de la semana: no se cuentan días.
        assertNull(s?.daysLeft)
    }
}
