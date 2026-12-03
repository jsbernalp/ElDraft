package com.eldraft.backend.repository

import com.eldraft.backend.db.tables.AttendanceRecordsTable
import com.eldraft.backend.db.tables.ConvocatoriesTable
import com.eldraft.backend.db.tables.PlayerNoShowMarksTable
import com.eldraft.backend.db.tables.PlayerProfilesTable
import com.eldraft.backend.db.tables.PostulationsTable
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.countDistinct
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.time.LocalDateTime
import java.util.UUID

/** El escaneo de un jugador en una convocatoria. */
data class AttendanceScan(val scannedAt: LocalDateTime, val validated: Boolean)

/** Lo que la ficha del jugador guarda de su asistencia. */
data class AttendanceStats(val totalMatches: Int, val attendancePct: Double)

open class AttendanceRepository {

    /** True si el jugador tiene una postulación APROBADA en la convocatoria. */
    open fun isApprovedPlayer(convocatoryId: UUID, playerId: UUID): Boolean = transaction {
        PostulationsTable.selectAll()
            .where {
                (PostulationsTable.convocatoryId eq convocatoryId) and
                    (PostulationsTable.playerId eq playerId) and
                    (PostulationsTable.status eq "approved")
            }
            .limit(1)
            .any()
    }

    /** True si [userId] es el organizador de la convocatoria. */
    open fun isOrganizer(convocatoryId: UUID, userId: UUID): Boolean = transaction {
        ConvocatoriesTable.selectAll()
            .where {
                (ConvocatoriesTable.id eq convocatoryId) and
                    (ConvocatoriesTable.organizerId eq userId)
            }
            .limit(1)
            .any()
    }

    /**
     * True si [userId] puede registrar asistencia en la convocatoria: jugador
     * aprobado O el organizador (que ahora también escanea para marcar presencia).
     */
    open fun canAttend(convocatoryId: UUID, userId: UUID): Boolean =
        isApprovedPlayer(convocatoryId, userId) || isOrganizer(convocatoryId, userId)

    /** True si ya existe un registro de asistencia para este jugador y convocatoria. */
    open fun hasAttendance(convocatoryId: UUID, playerId: UUID): Boolean = transaction {
        AttendanceRecordsTable.selectAll()
            .where {
                (AttendanceRecordsTable.convocatoryId eq convocatoryId) and
                    (AttendanceRecordsTable.playerId eq playerId)
            }
            .limit(1)
            .any()
    }

    /**
     * Registra la asistencia validada del jugador. El [qrCode] guardado es único
     * por jugador (token#playerId) para respetar el índice único de la columna.
     */
    open fun recordAttendance(
        convocatoryId: UUID,
        playerId: UUID,
        qrCode: String,
        expiresAt: LocalDateTime,
        scannedAt: LocalDateTime,
    ) = transaction {
        AttendanceRecordsTable.insert {
            it[AttendanceRecordsTable.convocatoryId] = convocatoryId
            it[AttendanceRecordsTable.playerId] = playerId
            it[AttendanceRecordsTable.qrCode] = qrCode
            it[qrExpiresAt] = expiresAt
            it[AttendanceRecordsTable.scannedAt] = scannedAt
            it[validated] = true
        }
        Unit
    }

    /**
     * El escaneo del jugador en la convocatoria, o null si no escaneó. Si por
     * alguna razón hay más de uno, se toma el primero.
     */
    open fun findScan(convocatoryId: UUID, playerId: UUID): AttendanceScan? = transaction {
        AttendanceRecordsTable.selectAll()
            .where {
                (AttendanceRecordsTable.convocatoryId eq convocatoryId) and
                    (AttendanceRecordsTable.playerId eq playerId)
            }
            .orderBy(AttendanceRecordsTable.scannedAt, SortOrder.ASC_NULLS_LAST)
            .limit(1)
            .firstOrNull()
            ?.let { row ->
                val at = row[AttendanceRecordsTable.scannedAt] ?: return@let null
                AttendanceScan(scannedAt = at, validated = row[AttendanceRecordsTable.validated])
            }
    }

    /** total_matches y attendance_pct de la ficha del jugador; null si no tiene ficha. */
    open fun findStats(playerId: UUID): AttendanceStats? = transaction {
        PlayerProfilesTable.selectAll()
            .where { PlayerProfilesTable.userId eq playerId }
            .singleOrNull()
            ?.let {
                AttendanceStats(
                    totalMatches = it[PlayerProfilesTable.totalMatches],
                    attendancePct = it[PlayerProfilesTable.attendancePct],
                )
            }
    }

    /**
     * Recalcula las dos cifras de asistencia de la ficha del jugador.
     *
     * attendance_pct sigue el modelo EXPLÍCITO: la asistencia la define el
     * organizador, no el escaneo. Un convocado se considera PRESENTE a menos que
     * el organizador lo haya marcado como ausente (fila en PlayerNoShowMarksTable).
     *
     *   attendance_pct = (aprobados − marcas de no-show) / aprobados * 100
     *
     * total_matches, en cambio, cuenta solo partidos JUGADOS de verdad: las
     * asistencias validadas por QR (attendance_records con validated = true).
     * Es el número que sube de nivel el Cromo, así que no puede crecer por una
     * aprobación a un partido al que el jugador no fue. El mismo cálculo se
     * aplica a todas las fichas al arrancar (backfill en plugins/Databases.kt).
     *
     * Si no tiene ficha, no hace nada.
     */
    open fun recomputeAttendancePct(playerId: UUID) = transaction {
        val approved = PostulationsTable.selectAll()
            .where { (PostulationsTable.playerId eq playerId) and (PostulationsTable.status eq "approved") }
            .count()
        val noShows = PlayerNoShowMarksTable.selectAll()
            .where { PlayerNoShowMarksTable.playerId eq playerId }
            .count()
        val present = (approved - noShows).coerceAtLeast(0)
        // Partidos distintos, no filas: un partido cuenta una vez aunque haya
        // más de un registro validado.
        val matchesPlayed = AttendanceRecordsTable.convocatoryId.countDistinct()
        val validatedScans = AttendanceRecordsTable.select(matchesPlayed)
            .where { (AttendanceRecordsTable.playerId eq playerId) and (AttendanceRecordsTable.validated eq true) }
            .single()[matchesPlayed]

        val pct = if (approved > 0) (present.toDouble() / approved.toDouble()) * 100.0 else 100.0

        PlayerProfilesTable.update({ PlayerProfilesTable.userId eq playerId }) {
            it[attendancePct] = pct
            it[totalMatches] = validatedScans.toInt()
        }
        Unit
    }
}
