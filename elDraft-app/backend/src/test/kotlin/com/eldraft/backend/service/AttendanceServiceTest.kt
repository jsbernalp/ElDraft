package com.eldraft.backend.service

import com.eldraft.backend.attendance.QrTokenService
import com.eldraft.backend.repository.AttendanceRepository
import com.eldraft.backend.repository.AttendanceScan
import com.eldraft.backend.repository.AttendanceStats
import com.eldraft.backend.repository.ConvocatoryRecord
import com.eldraft.backend.repository.ConvocatoryRepository
import com.eldraft.backend.repository.PositionSlot
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AttendanceServiceTest {

    private val organizerId = UUID.randomUUID()
    private val playerId = UUID.randomUUID()
    private val convocatoryId = UUID.randomUUID()
    private val qrTokens = QrTokenService(secret = "test-secret-1234567890")

    private fun convocatory(organizer: UUID = organizerId, status: String = "active") = ConvocatoryRecord(
        id = convocatoryId, organizerId = organizer, lat = 6.2, lng = -75.5,
        addressText = null, slotsNeeded = 3, positionRequired = "Delantero",
        positionSlots = listOf(PositionSlot("Delantero", 3)),
        fee = 0.0, format = "Fútbol 5", ambiente = "Recocha", status = status,
        scheduledAt = "2026-06-10T19:00:00",
    )

    private class FakeConvocatoryRepo(val record: ConvocatoryRecord?) : ConvocatoryRepository() {
        override fun findById(id: UUID): ConvocatoryRecord? = record
    }

    private class FakeAttendanceRepo(
        val approved: Boolean = true,
        val organizerOf: UUID? = null,
        var alreadyAttended: Boolean = false,
        val stats: AttendanceStats? = AttendanceStats(totalMatches = 12, attendancePct = 97.5),
    ) : AttendanceRepository() {
        var recordCount = 0
        var recomputeCount = 0
        val recorded get() = recordCount > 0
        val recomputed get() = recomputeCount > 0
        /** Escaneos guardados: (convocatoria, jugador) → hora del escaneo. */
        val scans = mutableMapOf<Pair<UUID, UUID>, LocalDateTime>()
        override fun isApprovedPlayer(convocatoryId: UUID, playerId: UUID) = approved
        override fun isOrganizer(convocatoryId: UUID, userId: UUID) = userId == organizerOf
        override fun canAttend(convocatoryId: UUID, userId: UUID) =
            isApprovedPlayer(convocatoryId, userId) || isOrganizer(convocatoryId, userId)
        override fun hasAttendance(convocatoryId: UUID, playerId: UUID) =
            alreadyAttended || (convocatoryId to playerId) in scans
        override fun recordAttendance(
            convocatoryId: UUID,
            playerId: UUID,
            qrCode: String,
            expiresAt: LocalDateTime,
            scannedAt: LocalDateTime,
        ) {
            recordCount++
            scans[convocatoryId to playerId] = scannedAt
        }
        override fun recomputeAttendancePct(playerId: UUID) { recomputeCount++ }
        override fun findScan(convocatoryId: UUID, playerId: UUID): AttendanceScan? =
            scans[convocatoryId to playerId]?.let { AttendanceScan(scannedAt = it, validated = true) }
        override fun findStats(playerId: UUID): AttendanceStats? = stats
    }

    /** Por defecto, 10 minutos antes del partido: dentro de la ventana del QR. */
    private fun service(conv: ConvocatoryRepository, att: AttendanceRepository, clock: Clock = bogotaAt(18, 50)) =
        AttendanceService(conv, att, qrTokens, clock)

    /** Reloj fijo en hora de Colombia el día del partido (2026-06-10). */
    private fun bogotaAt(hour: Int, minute: Int): Clock {
        val zone = ZoneId.of("America/Bogota")
        return Clock.fixed(LocalDateTime.of(2026, 6, 10, hour, minute).atZone(zone).toInstant(), zone)
    }

    /** El partido empieza a las 19:00; desplaza el reloj [minutes] respecto al inicio. */
    private fun minutesFromStart(minutes: Long): Clock {
        val zone = ZoneId.of("America/Bogota")
        val at = LocalDateTime.of(2026, 6, 10, 19, 0).plusMinutes(minutes)
        return Clock.fixed(at.atZone(zone).toInstant(), zone)
    }

    private fun token() = qrTokens.generate(convocatoryId.toString(), 600)

    // --- generateQr ---

    @Test
    fun organizador_genera_qr() {
        val att = FakeAttendanceRepo(approved = false, organizerOf = organizerId)
        val svc = service(FakeConvocatoryRepo(convocatory()), att)
        val qr = svc.generateQr(convocatoryId, organizerId)
        assertTrue(qr.token.isNotBlank())
        assertEquals(600, qr.expiresInSeconds)
    }

    @Test
    fun jugador_aprobado_tambien_genera_qr() {
        // Ahora cualquier participante aprobado puede generar el QR (para que el
        // organizador lo escane y marque su presencia).
        val svc = service(FakeConvocatoryRepo(convocatory()), FakeAttendanceRepo(approved = true))
        val qr = svc.generateQr(convocatoryId, playerId)
        assertTrue(qr.token.isNotBlank())
    }

    @Test
    fun no_participante_no_genera_qr() {
        // Ni aprobado ni organizador → no puede generar.
        val att = FakeAttendanceRepo(approved = false, organizerOf = null)
        val svc = service(FakeConvocatoryRepo(convocatory()), att)
        assertFailsWith<AttendanceForbidden> { svc.generateQr(convocatoryId, playerId) }
    }

    @Test
    fun generar_qr_convocatoria_inexistente_falla() {
        val svc = service(FakeConvocatoryRepo(null), FakeAttendanceRepo())
        assertFailsWith<AttendanceNotFound> { svc.generateQr(convocatoryId, organizerId) }
    }

    // --- scan ---

    @Test
    fun jugador_aprobado_escanea_y_registra() {
        val att = FakeAttendanceRepo(approved = true)
        val svc = service(FakeConvocatoryRepo(convocatory()), att)
        val token = qrTokens.generate(convocatoryId.toString(), 600)
        val result = svc.scan(token, playerId)
        assertTrue(result.validated)
        assertTrue(att.recorded)
        assertTrue(att.recomputed)
    }

    @Test
    fun qr_invalido_falla() {
        val svc = service(FakeConvocatoryRepo(convocatory()), FakeAttendanceRepo())
        assertFailsWith<AttendanceInvalidQr> { svc.scan("token-basura", playerId) }
    }

    @Test
    fun qr_expirado_falla() {
        val svc = service(FakeConvocatoryRepo(convocatory()), FakeAttendanceRepo())
        val expired = qrTokens.generate(convocatoryId.toString(), -1)
        assertFailsWith<AttendanceInvalidQr> { svc.scan(expired, playerId) }
    }

    @Test
    fun organizador_escanea_y_registra_su_presencia() {
        // El organizador ya no se asume presente: escanea (un aprobado le generó
        // el QR) para registrar su asistencia.
        val att = FakeAttendanceRepo(approved = false, organizerOf = organizerId)
        val svc = service(FakeConvocatoryRepo(convocatory()), att)
        val token = qrTokens.generate(convocatoryId.toString(), 600)
        val result = svc.scan(token, organizerId)
        assertTrue(result.validated)
        assertTrue(att.recorded)
    }

    @Test
    fun no_participante_no_registra() {
        // Ni aprobado ni organizador → no puede escanear.
        val att = FakeAttendanceRepo(approved = false, organizerOf = null)
        val svc = service(FakeConvocatoryRepo(convocatory()), att)
        val token = qrTokens.generate(convocatoryId.toString(), 600)
        assertFailsWith<AttendanceForbidden> { svc.scan(token, playerId) }
    }

    @Test
    fun asistencia_duplicada_falla() {
        val att = FakeAttendanceRepo(approved = true, alreadyAttended = true)
        val svc = service(FakeConvocatoryRepo(convocatory()), att)
        val token = qrTokens.generate(convocatoryId.toString(), 600)
        assertFailsWith<AttendanceConflict> { svc.scan(token, playerId) }
    }

    @Test
    fun doble_escaneo_registra_una_sola_vez() {
        val att = FakeAttendanceRepo(approved = true)
        val svc = service(FakeConvocatoryRepo(convocatory()), att)
        val token = qrTokens.generate(convocatoryId.toString(), 600)
        svc.scan(token, playerId)
        assertFailsWith<AttendanceConflict> { svc.scan(token, playerId) }
        assertEquals(1, att.recordCount)
        assertEquals(1, att.recomputeCount)
    }

    // --- ventana del partido y cancelación ---

    private fun assertNothingRecorded(att: FakeAttendanceRepo) {
        assertEquals(0, att.recordCount)
        assertEquals(0, att.recomputeCount)
    }

    @Test
    fun escanear_61_minutos_antes_se_rechaza() {
        val att = FakeAttendanceRepo(approved = true)
        val svc = service(FakeConvocatoryRepo(convocatory()), att, minutesFromStart(-61))
        assertFailsWith<AttendanceWindowClosed> { svc.scan(token(), playerId) }
        assertNothingRecorded(att)
    }

    @Test
    fun escanear_60_minutos_antes_vale() {
        val att = FakeAttendanceRepo(approved = true)
        val svc = service(FakeConvocatoryRepo(convocatory()), att, minutesFromStart(-60))
        assertTrue(svc.scan(token(), playerId).validated)
        assertEquals(1, att.recordCount)
    }

    @Test
    fun escanear_45_minutos_despues_vale() {
        val att = FakeAttendanceRepo(approved = true)
        val svc = service(FakeConvocatoryRepo(convocatory()), att, minutesFromStart(45))
        assertTrue(svc.scan(token(), playerId).validated)
        assertEquals(1, att.recordCount)
    }

    @Test
    fun escanear_46_minutos_despues_se_rechaza() {
        val att = FakeAttendanceRepo(approved = true)
        val svc = service(FakeConvocatoryRepo(convocatory()), att, minutesFromStart(46))
        assertFailsWith<AttendanceWindowClosed> { svc.scan(token(), playerId) }
        assertNothingRecorded(att)
    }

    @Test
    fun escanear_convocatoria_cancelada_se_rechaza_aun_dentro_de_ventana() {
        val att = FakeAttendanceRepo(approved = true)
        val svc = service(FakeConvocatoryRepo(convocatory(status = "cancelled")), att, minutesFromStart(-10))
        assertFailsWith<AttendanceConvocatoryCancelled> { svc.scan(token(), playerId) }
        assertNothingRecorded(att)
    }

    @Test
    fun generar_qr_fuera_de_ventana_se_rechaza() {
        val svc = service(FakeConvocatoryRepo(convocatory()), FakeAttendanceRepo(approved = true), minutesFromStart(-61))
        assertFailsWith<AttendanceWindowClosed> { svc.generateQr(convocatoryId, playerId) }
    }

    @Test
    fun generar_qr_de_convocatoria_cancelada_se_rechaza() {
        val svc = service(FakeConvocatoryRepo(convocatory(status = "cancelled")), FakeAttendanceRepo(approved = true))
        assertFailsWith<AttendanceConvocatoryCancelled> { svc.generateQr(convocatoryId, playerId) }
    }

    // --- summary ---

    private fun scanAt(clock: Clock, att: FakeAttendanceRepo, who: UUID = playerId): AttendanceService {
        val svc = service(FakeConvocatoryRepo(convocatory()), att, clock)
        svc.scan(qrTokens.generate(convocatoryId.toString(), 600), who)
        return svc
    }

    @Test
    fun resumen_llegar_8_minutos_antes() {
        val att = FakeAttendanceRepo(approved = true)
        val summary = scanAt(bogotaAt(18, 52), att).summary(convocatoryId, playerId)
        assertEquals(8, summary.minutesBeforeStart)
        assertEquals("2026-06-10T18:52:00", summary.scannedAt)
        assertEquals("2026-06-10T19:00:00", summary.scheduledAt)
        assertEquals("Fútbol 5", summary.format)
        assertTrue(summary.validated)
        assertEquals(12, summary.totalMatches)
        assertEquals(97.5, summary.attendancePct)
    }

    @Test
    fun resumen_llegar_5_minutos_tarde_es_negativo() {
        val att = FakeAttendanceRepo(approved = true)
        val summary = scanAt(bogotaAt(19, 5), att).summary(convocatoryId, playerId)
        assertEquals(-5, summary.minutesBeforeStart)
    }

    @Test
    fun resumen_del_organizador_que_escaneo() {
        val att = FakeAttendanceRepo(approved = false, organizerOf = organizerId)
        val summary = scanAt(bogotaAt(19, 0), att, who = organizerId).summary(convocatoryId, organizerId)
        assertEquals(0, summary.minutesBeforeStart)
    }

    @Test
    fun resumen_no_participante_es_forbidden() {
        val att = FakeAttendanceRepo(approved = false, organizerOf = null)
        val svc = service(FakeConvocatoryRepo(convocatory()), att, bogotaAt(18, 52))
        assertFailsWith<AttendanceForbidden> { svc.summary(convocatoryId, playerId) }
    }

    @Test
    fun resumen_participante_sin_escaneo_es_not_found() {
        val att = FakeAttendanceRepo(approved = true)
        val svc = service(FakeConvocatoryRepo(convocatory()), att, bogotaAt(18, 52))
        assertFailsWith<AttendanceNotFound> { svc.summary(convocatoryId, playerId) }
    }

    @Test
    fun resumen_de_convocatoria_inexistente_es_not_found() {
        val svc = service(FakeConvocatoryRepo(null), FakeAttendanceRepo(approved = true))
        assertFailsWith<AttendanceNotFound> { svc.summary(convocatoryId, playerId) }
    }

    // --- perfil de pruebas (GameRules.TESTING) ---

    /** El partido empieza a las 19:00; desplaza el reloj [seconds] respecto al inicio. */
    private fun secondsFromStart(seconds: Long): Clock {
        val zone = ZoneId.of("America/Bogota")
        val at = LocalDateTime.of(2026, 6, 10, 19, 0).plusSeconds(seconds)
        return Clock.fixed(at.atZone(zone).toInstant(), zone)
    }

    private fun testingService(att: AttendanceRepository, clock: Clock) =
        AttendanceService(FakeConvocatoryRepo(convocatory()), att, qrTokens, clock, GameRules.TESTING)

    @Test
    fun con_el_perfil_de_pruebas_el_qr_abre_a_menos_2_y_cierra_a_mas_5() {
        assertTrue(testingService(FakeAttendanceRepo(approved = true), secondsFromStart(-120)).scan(token(), playerId).validated)
        assertTrue(testingService(FakeAttendanceRepo(approved = true), secondsFromStart(300)).scan(token(), playerId).validated)

        val early = FakeAttendanceRepo(approved = true)
        assertFailsWith<AttendanceWindowClosed> { testingService(early, secondsFromStart(-121)).scan(token(), playerId) }
        assertNothingRecorded(early)
        val late = FakeAttendanceRepo(approved = true)
        assertFailsWith<AttendanceWindowClosed> { testingService(late, secondsFromStart(301)).scan(token(), playerId) }
        assertNothingRecorded(late)
    }

    @Test
    fun el_mensaje_de_ventana_de_produccion_es_el_de_siempre_y_el_de_pruebas_cita_sus_plazos() {
        val prod = assertFailsWith<AttendanceWindowClosed> {
            service(FakeConvocatoryRepo(convocatory()), FakeAttendanceRepo(approved = true), minutesFromStart(-61)).scan(token(), playerId)
        }
        assertEquals(
            "El QR solo se puede leer desde una hora antes hasta 45 minutos después del inicio del partido",
            prod.message,
        )
        val testing = assertFailsWith<AttendanceWindowClosed> {
            testingService(FakeAttendanceRepo(approved = true), minutesFromStart(-3)).scan(token(), playerId)
        }
        assertEquals(
            "El QR solo se puede leer desde 2 minutos antes hasta 5 minutos después del inicio del partido",
            testing.message,
        )
    }

    @Test
    fun la_llegada_sin_qr_registra_con_las_mismas_reglas_que_el_escaneo() {
        val att = FakeAttendanceRepo(approved = true)
        val result = testingService(att, secondsFromStart(-60)).registerWithoutQr(convocatoryId, playerId)
        assertTrue(result.validated)
        assertEquals(1, att.recordCount)
        assertEquals(1, att.recomputeCount)

        // Fuera de la ventana: lo mismo que el QR.
        val outside = FakeAttendanceRepo(approved = true)
        assertFailsWith<AttendanceWindowClosed> {
            testingService(outside, secondsFromStart(301)).registerWithoutQr(convocatoryId, playerId)
        }
        assertNothingRecorded(outside)

        // Ya registrada: conflicto, como el doble escaneo.
        assertFailsWith<AttendanceConflict> {
            testingService(att, secondsFromStart(0)).registerWithoutQr(convocatoryId, playerId)
        }
    }

    @Test
    fun la_llegada_sin_qr_de_un_no_participante_es_forbidden() {
        val att = FakeAttendanceRepo(approved = false, organizerOf = null)
        assertFailsWith<AttendanceForbidden> {
            testingService(att, secondsFromStart(0)).registerWithoutQr(convocatoryId, playerId)
        }
        assertNothingRecorded(att)
    }
}
