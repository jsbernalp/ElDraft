package com.eldraft.backend.service

import com.eldraft.backend.attendance.QrTokenService
import com.eldraft.backend.repository.AttendanceRepository
import com.eldraft.backend.repository.ConvocatoryRecord
import com.eldraft.backend.repository.ConvocatoryRepository
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID

/** Errores de dominio de asistencia (las rutas los mapean a HTTP). */
class AttendanceForbidden(message: String) : RuntimeException(message)
class AttendanceConflict(message: String) : RuntimeException(message)
class AttendanceNotFound(message: String) : RuntimeException(message)
class AttendanceInvalidQr(message: String) : RuntimeException(message)
/** El QR se intentó usar fuera de la ventana del partido (ver [AttendanceService.scan]). */
class AttendanceWindowClosed(message: String) : RuntimeException(message)
/** La convocatoria fue cancelada: no hay asistencia que registrar. */
class AttendanceConvocatoryCancelled(message: String) : RuntimeException(message)

/** QR generado para una convocatoria. */
data class GeneratedQr(val token: String, val expiresInSeconds: Long)

/** Resultado de un escaneo validado. */
data class ScanResult(val convocatoryId: String, val playerId: String, val validated: Boolean)

/**
 * Resumen del partido para quien escaneó (pantalla de celebración tras el QR).
 *
 * [minutesBeforeStart] es positivo si llegó antes de la hora, 0 a la hora y
 * negativo si llegó tarde; null solo si la fecha del partido no se pudo leer.
 * [totalMatches] / [attendancePct] son null si quien consulta no tiene ficha.
 */
data class MatchSummaryResult(
    val validated: Boolean,
    val scannedAt: String,
    val scheduledAt: String,
    val minutesBeforeStart: Int?,
    val format: String,
    val addressText: String?,
    val totalMatches: Int?,
    val attendancePct: Double?,
)

/**
 * Lógica de asistencia por QR:
 *  - Cualquier participante (jugador aprobado u organizador) genera el QR de la
 *    convocatoria (con expiración).
 *  - Un participante lo escanea para registrar asistencia, lo que recalcula su
 *    attendance_pct. El organizador también escanea (un aprobado le genera el QR),
 *    para que su presencia deje de asumirse.
 */
class AttendanceService(
    private val convocatories: ConvocatoryRepository,
    private val attendance: AttendanceRepository,
    private val qrTokens: QrTokenService,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val rules: GameRules = GameRules.PRODUCTION,
) {
    /**
     * Genera el QR de la convocatoria. Lo puede hacer cualquier participante:
     * el organizador o un jugador aprobado (así un aprobado puede mostrarle el
     * QR al organizador para que marque su asistencia).
     */
    fun generateQr(convocatoryId: UUID, requesterId: UUID): GeneratedQr {
        val c = convocatories.findById(convocatoryId)
            ?: throw AttendanceNotFound("Convocatoria no encontrada")
        if (!attendance.canAttend(convocatoryId, requesterId)) {
            throw AttendanceForbidden("Solo los participantes pueden generar el QR")
        }
        // Mismas reglas que el escaneo: un QR que no se podría leer no se entrega.
        requireScannable(c)
        val token = qrTokens.generate(convocatoryId.toString(), QR_TTL_SECONDS)
        return GeneratedQr(token = token, expiresInSeconds = QR_TTL_SECONDS)
    }

    /**
     * Valida el QR escaneado por un participante y registra su asistencia.
     * Reglas: token válido y vigente, y luego las de [register].
     */
    fun scan(token: String, playerId: UUID): ScanResult {
        val convocatoryId = when (val v = qrTokens.validate(token)) {
            is QrTokenService.Validation.Valid -> UUID.fromString(v.convocatoryId)
            QrTokenService.Validation.Expired -> throw AttendanceInvalidQr("El código QR expiró. Pide al organizador uno nuevo.")
            QrTokenService.Validation.BadSignature,
            QrTokenService.Validation.Malformed -> throw AttendanceInvalidQr("Código QR inválido")
        }
        return register(convocatoryId, playerId, qrCode = "$token#$playerId")
    }

    /**
     * Registra la llegada de [playerId] SIN QR, con las mismas reglas que [scan]
     * menos el token. Solo la usa el perfil de pruebas (`/dev/attendance/scan`),
     * para probar con un solo emulador, que no tiene cámara que lea el QR.
     */
    fun registerWithoutQr(convocatoryId: UUID, playerId: UUID): ScanResult =
        register(convocatoryId, playerId, qrCode = "dev:$convocatoryId#$playerId")

    /**
     * Reglas de la llegada, ya con el partido identificado: participante
     * (aprobado u organizador) en la convocatoria, convocatoria no cancelada,
     * dentro de la ventana del partido ([GameRules.scanOpensBefore] antes a
     * [GameRules.scanClosesAfter] después del inicio) y sin asistencia previa.
     * Todo se valida antes de registrar nada: el escaneo alimenta total_matches
     * y los niveles del Cromo. [qrCode] es único por jugador (respeta el índice
     * único de la columna).
     */
    private fun register(convocatoryId: UUID, playerId: UUID, qrCode: String): ScanResult {
        val c = convocatories.findById(convocatoryId)
            ?: throw AttendanceNotFound("Convocatoria no encontrada")

        if (!attendance.canAttend(convocatoryId, playerId)) {
            throw AttendanceForbidden("No participas en esta convocatoria")
        }
        requireScannable(c)
        if (attendance.hasAttendance(convocatoryId, playerId)) {
            throw AttendanceConflict("Ya registraste tu asistencia a este partido")
        }

        val now = LocalDateTime.now(clock)
        attendance.recordAttendance(
            convocatoryId = convocatoryId,
            playerId = playerId,
            qrCode = qrCode,
            expiresAt = now.plusSeconds(QR_TTL_SECONDS),
            scannedAt = now,
        )
        attendance.recomputeAttendancePct(playerId)

        return ScanResult(
            convocatoryId = convocatoryId.toString(),
            playerId = playerId.toString(),
            validated = true,
        )
    }

    /**
     * Resumen del partido para [requesterId]: a qué hora llegó respecto al inicio
     * y cómo quedaron sus cifras. Solo para participantes (aprobado u
     * organizador) y solo si ya escanearon.
     */
    fun summary(convocatoryId: UUID, requesterId: UUID): MatchSummaryResult {
        val c = convocatories.findById(convocatoryId)
            ?: throw AttendanceNotFound("Convocatoria no encontrada")
        if (!attendance.canAttend(convocatoryId, requesterId)) {
            throw AttendanceForbidden("No participas en esta convocatoria")
        }
        val scan = attendance.findScan(convocatoryId, requesterId)
            ?: throw AttendanceNotFound("Todavía no registraste tu llegada a este partido")
        val stats = attendance.findStats(requesterId)
        val minutesBefore = parseSchedule(c.scheduledAt)
            ?.let { Duration.between(scan.scannedAt, it).toMinutes().toInt() }
        return MatchSummaryResult(
            validated = scan.validated,
            scannedAt = scan.scannedAt.format(ISO),
            scheduledAt = c.scheduledAt,
            minutesBeforeStart = minutesBefore,
            format = c.format,
            addressText = c.addressText,
            totalMatches = stats?.totalMatches,
            attendancePct = stats?.attendancePct,
        )
    }

    /**
     * Rechaza convocatorias canceladas y momentos fuera de la ventana del
     * partido. `scheduled_at` es hora local de Bogotá (la zona del backend), así
     * que se compara contra `LocalDateTime.now(clock)`. Si la fecha no se puede
     * leer se rechaza: sin hora de inicio no hay ventana que respetar.
     */
    private fun requireScannable(c: ConvocatoryRecord) {
        if (c.status == "cancelled") {
            throw AttendanceConvocatoryCancelled("Este partido fue cancelado")
        }
        val start = parseSchedule(c.scheduledAt)
            ?: throw AttendanceWindowClosed(rules.scanWindowMessage())
        val now = LocalDateTime.now(clock)
        if (now.isBefore(start.minus(rules.scanOpensBefore)) ||
            now.isAfter(start.plus(rules.scanClosesAfter))
        ) {
            throw AttendanceWindowClosed(rules.scanWindowMessage())
        }
    }

    private companion object {
        val ISO: java.time.format.DateTimeFormatter = java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME

        const val QR_TTL_SECONDS = 600L // 10 minutos
    }
}
