package com.eldraft.domain.usecase

import com.eldraft.core.network.eldraftJson
import com.eldraft.data.models.AttendanceQr
import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.MatchSummary
import com.eldraft.data.models.NoShowStatus
import com.eldraft.data.models.PlayerAttendanceRow
import com.eldraft.domain.repository.AttendanceRepository
import com.eldraft.domain.usecase.attendance.GenerateAttendanceQrUseCase
import com.eldraft.domain.usecase.attendance.GetMatchSummaryUseCase
import com.eldraft.domain.usecase.attendance.ScanAttendanceUseCase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeAttendanceRepository : AttendanceRepository {
    var generatedFor: String? = null
    var scannedCode: String? = null
    var summaryFor: String? = null
    override suspend fun generateQr(convocatoryId: String): AttendanceQr {
        generatedFor = convocatoryId
        return AttendanceQr(qrCode = "token-$convocatoryId", expiresInSeconds = 600)
    }
    override suspend fun scan(qrCode: String): AttendanceScanResult {
        scannedCode = qrCode
        return AttendanceScanResult(validated = true, convocatoryId = "c1", playerId = "u1")
    }

    override suspend fun matchSummary(convocatoryId: String): MatchSummary {
        summaryFor = convocatoryId
        return MatchSummary(
            convocatoryId = convocatoryId,
            validated = true,
            scannedAt = "2026-06-10T18:52:00",
            scheduledAt = "2026-06-10T19:00:00",
            minutesBeforeStart = 8,
            format = "Fútbol 5",
            totalMatches = 21,
            attendancePct = 96.0,
        )
    }

    // Miembros que AttendanceRepository ganó después de escribirse estos tests. Sin
    // implementar aquí, TODO el source set de commonTest dejaba de compilar.
    // Los casos de uso de este archivo no los tocan.
    override suspend fun reportNoShow(convocatoryId: String): NoShowStatus = error("no usado")
    override suspend fun noShowStatus(convocatoryId: String): NoShowStatus = error("no usado")
    override suspend fun attendanceList(convocatoryId: String): List<PlayerAttendanceRow> = error("no usado")
    override suspend fun declareAttendance(
        convocatoryId: String,
        absentPlayerIds: List<String>,
    ): List<PlayerAttendanceRow> = error("no usado")
}

class AttendanceUseCasesTest {

    @Test
    fun generar_qr_delega_al_repo() = runTest {
        val repo = FakeAttendanceRepository()
        val qr = GenerateAttendanceQrUseCase(repo)("c1")
        assertEquals("c1", repo.generatedFor)
        assertEquals(600, qr.expiresInSeconds)
    }

    @Test
    fun generar_qr_convocatoria_vacia_falla() = runTest {
        val repo = FakeAttendanceRepository()
        assertFailsWith<IllegalArgumentException> { GenerateAttendanceQrUseCase(repo)("") }
    }

    @Test
    fun escanear_delega_al_repo() = runTest {
        val repo = FakeAttendanceRepository()
        val result = ScanAttendanceUseCase(repo)("token-x")
        assertEquals("token-x", repo.scannedCode)
        assertTrue(result.validated)
    }

    @Test
    fun escanear_codigo_vacio_falla() = runTest {
        val repo = FakeAttendanceRepository()
        assertFailsWith<IllegalArgumentException> { ScanAttendanceUseCase(repo)("") }
    }

    @Test
    fun resumen_delega_al_repo() = runTest {
        val repo = FakeAttendanceRepository()
        val summary = GetMatchSummaryUseCase(repo)("c1")
        assertEquals("c1", repo.summaryFor)
        assertEquals(8, summary.minutesBeforeStart)
        assertEquals(21, summary.totalMatches)
    }

    @Test
    fun resumen_con_id_vacio_falla_sin_llamar_repo() = runTest {
        val repo = FakeAttendanceRepository()
        assertFailsWith<IllegalArgumentException> { GetMatchSummaryUseCase(repo)(" ") }
        assertNull(repo.summaryFor)
    }

    @Test
    fun resumen_sin_campos_opcionales_se_decodifica() {
        val json = """{"convocatoryId":"c1","validated":true,"scannedAt":"2026-06-10T19:05:00",
            "scheduledAt":"2026-06-10T19:00:00","format":"Fútbol 5"}"""
        val summary = eldraftJson.decodeFromString(MatchSummary.serializer(), json)
        assertTrue(summary.validated)
        assertNull(summary.minutesBeforeStart)
        assertNull(summary.addressText)
        assertNull(summary.totalMatches)
        assertNull(summary.attendancePct)
    }

    @Test
    fun resumen_con_puntos_y_racha_se_decodifica() {
        val json = """{"convocatoryId":"c1","validated":true,"scannedAt":"2026-11-30T17:51:14",
            "scheduledAt":"2026-11-30T18:00:00","format":"Fútbol 5",
            "points":{"status":"pending","lines":[{"reason":"attendance","points":20},
              {"reason":"early_arrival","points":10}],"validatedCount":1,"minAttendees":4},
            "streak":{"current":1,"best":1,"freezes":1,"maxFreezes":2,"weeksPerFreeze":4,"thisWeekPlayed":true}}"""
        val summary = eldraftJson.decodeFromString(MatchSummary.serializer(), json)
        val points = assertNotNull(summary.points)
        assertEquals("pending", points.status)
        assertEquals(listOf(20, 10), points.lines.map { it.points })
        assertEquals(1, points.validatedCount)
        assertEquals(4, points.minAttendees)
        val streak = assertNotNull(summary.streak)
        assertEquals(1, streak.current)
        assertTrue(streak.thisWeekPlayed)
    }

    @Test
    fun resumen_con_puntos_y_racha_nulos_se_decodifica() {
        val json = """{"convocatoryId":"c1","validated":true,"scannedAt":"2026-11-30T17:51:14",
            "scheduledAt":"2026-11-30T18:00:00","format":"Fútbol 5","points":null,"streak":null}"""
        val summary = eldraftJson.decodeFromString(MatchSummary.serializer(), json)
        assertNull(summary.points)
        assertNull(summary.streak)
    }
}
