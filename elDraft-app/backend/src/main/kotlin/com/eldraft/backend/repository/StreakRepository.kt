package com.eldraft.backend.repository

import com.eldraft.backend.db.tables.AttendanceRecordsTable
import com.eldraft.backend.db.tables.ConvocatoriesTable
import com.eldraft.backend.db.tables.GamificationPushesTable
import com.eldraft.backend.db.tables.PlayerProfilesTable
import com.eldraft.backend.db.tables.StreakWeeksTable
import com.eldraft.backend.db.tables.UsersTable
import com.eldraft.backend.db.tables.WeeklyClosuresTable
import com.eldraft.backend.service.StreakState
import com.eldraft.backend.service.StreakStep
import org.jetbrains.exposed.sql.JoinType
import org.jetbrains.exposed.sql.Op
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.notExists
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/** Una semana ya cerrada de un jugador; [outcome] es played | frozen | broken. */
data class StreakWeekRecord(val weekStart: LocalDate, val outcome: String)

/** Un jugador con racha que esta semana todavía no juega (y tiene a dónde avisarle). */
data class AtRiskCandidate(val userId: UUID, val currentStreak: Int, val freezes: Int)

/**
 * Acceso a datos de la racha semanal y de los avisos de gamificación (capa 3a).
 * Clase y métodos `open` para los tests de servicio.
 */
open class StreakRepository {

    /** Semanas cuyo cierre terminó. */
    open fun closedWeeks(): Set<LocalDate> = transaction {
        WeeklyClosuresTable.select(WeeklyClosuresTable.weekStart)
            .where { WeeklyClosuresTable.closedAt.isNotNull() }
            .map { it[WeeklyClosuresTable.weekStart] }
            .toSet()
    }

    /** Marca que el cierre de la semana empezó (si ya había empezado, no hace nada). */
    open fun startClosure(weekStart: LocalDate, now: LocalDateTime) {
        transaction {
            WeeklyClosuresTable.insertIgnore {
                it[WeeklyClosuresTable.weekStart] = weekStart
                it[startedAt] = now
            }
        }
    }

    open fun finishClosure(weekStart: LocalDate, now: LocalDateTime) {
        transaction {
            WeeklyClosuresTable.update({
                (WeeklyClosuresTable.weekStart eq weekStart) and WeeklyClosuresTable.closedAt.isNull()
            }) {
                it[closedAt] = now
            }
        }
    }

    /**
     * A quién hay que cerrarle la semana: fichas con racha > 0 más fichas que
     * jugaron en [from, until), menos las que ya tienen fila esa semana (así un
     * cierre retomado solo procesa a los que faltan).
     */
    open fun playersToEvaluate(
        weekStart: LocalDate,
        from: LocalDateTime,
        until: LocalDateTime,
        since: LocalDateTime,
    ): List<UUID> = transaction {
        val withStreak = PlayerProfilesTable.select(PlayerProfilesTable.userId)
            .where { PlayerProfilesTable.currentStreak greater 0 }
            .map { it[PlayerProfilesTable.userId].value }
        val played = scansJoin()
            .join(PlayerProfilesTable, JoinType.INNER, AttendanceRecordsTable.playerId, PlayerProfilesTable.userId)
            .select(AttendanceRecordsTable.playerId)
            .where { scanFilter(from, until, since) }
            .withDistinct()
            .map { it[AttendanceRecordsTable.playerId].value }
        val done = StreakWeeksTable.select(StreakWeeksTable.playerId)
            .where { StreakWeeksTable.weekStart eq weekStart }
            .map { it[StreakWeeksTable.playerId].value }
            .toSet()
        (withStreak + played).distinct().filterNot { it in done }
    }

    /**
     * True si el jugador tiene una asistencia validada con `scanned_at` en
     * [from, until), posterior a [since], en un partido no cancelado. La racha no
     * exige el mínimo de asistentes de los puntos.
     */
    open fun playedInWeek(
        playerId: UUID,
        from: LocalDateTime,
        until: LocalDateTime,
        since: LocalDateTime,
    ): Boolean = transaction {
        scansJoin()
            .select(AttendanceRecordsTable.id)
            .where { (AttendanceRecordsTable.playerId eq playerId) and scanFilter(from, until, since) }
            .limit(1)
            .any()
    }

    /**
     * Aplica el cierre de la semana a un jugador en UNA transacción: inserta la
     * fila (insertIgnore sobre jugador+semana) y, solo si la insertó, actualiza
     * la ficha. False si esa semana ya estaba aplicada.
     */
    open fun applyWeek(playerId: UUID, weekStart: LocalDate, step: StreakStep, now: LocalDateTime): Boolean = transaction {
        val inserted = StreakWeeksTable.insertIgnore {
            it[StreakWeeksTable.playerId] = playerId
            it[StreakWeeksTable.weekStart] = weekStart
            it[outcome] = step.outcome.key
            it[streakAfter] = step.after.current
            it[freezesAfter] = step.after.freezes
            it[closedAt] = now
        }.insertedCount
        if (inserted == 0) return@transaction false
        PlayerProfilesTable.update({ PlayerProfilesTable.userId eq playerId }) {
            it[currentStreak] = step.after.current
            it[bestStreak] = step.after.best
            it[streakFreezes] = step.after.freezes
        }
        true
    }

    /** Racha de la ficha; null si el usuario no tiene ficha de jugador. */
    open fun streakOf(playerId: UUID): StreakState? = transaction {
        PlayerProfilesTable.select(
            PlayerProfilesTable.currentStreak,
            PlayerProfilesTable.bestStreak,
            PlayerProfilesTable.streakFreezes,
        )
            .where { PlayerProfilesTable.userId eq playerId }
            .singleOrNull()
            ?.let {
                StreakState(
                    current = it[PlayerProfilesTable.currentStreak],
                    best = it[PlayerProfilesTable.bestStreak],
                    freezes = it[PlayerProfilesTable.streakFreezes],
                )
            }
    }

    /** Semanas cerradas del jugador desde [fromWeek] (incluida), en orden. */
    open fun recentWeeks(playerId: UUID, fromWeek: LocalDate): List<StreakWeekRecord> = transaction {
        StreakWeeksTable.select(StreakWeeksTable.weekStart, StreakWeeksTable.outcome)
            .where { (StreakWeeksTable.playerId eq playerId) and (StreakWeeksTable.weekStart greaterEq fromWeek) }
            .orderBy(StreakWeeksTable.weekStart to SortOrder.ASC)
            .map { StreakWeekRecord(it[StreakWeeksTable.weekStart], it[StreakWeeksTable.outcome]) }
    }

    /**
     * Fichas con racha ≥ 1 que no jugaron en [from, until), con token FCM y sin
     * aviso de gamificación en [today].
     */
    open fun atRiskCandidates(
        from: LocalDateTime,
        until: LocalDateTime,
        since: LocalDateTime,
        today: LocalDate,
    ): List<AtRiskCandidate> = transaction {
        val playedThisWeek = scansJoin()
            .select(AttendanceRecordsTable.id)
            .where { (AttendanceRecordsTable.playerId eq PlayerProfilesTable.userId) and scanFilter(from, until, since) }
        val pushedToday = GamificationPushesTable.select(GamificationPushesTable.id)
            .where {
                (GamificationPushesTable.userId eq PlayerProfilesTable.userId) and
                    (GamificationPushesTable.sentOn eq today)
            }
        PlayerProfilesTable
            .join(UsersTable, JoinType.INNER, PlayerProfilesTable.userId, UsersTable.id)
            .select(PlayerProfilesTable.userId, PlayerProfilesTable.currentStreak, PlayerProfilesTable.streakFreezes)
            .where {
                (PlayerProfilesTable.currentStreak greaterEq 1) and
                    UsersTable.fcmToken.isNotNull() and
                    (UsersTable.fcmToken neq "") and
                    notExists(playedThisWeek) and
                    notExists(pushedToday)
            }
            .map {
                AtRiskCandidate(
                    userId = it[PlayerProfilesTable.userId].value,
                    currentStreak = it[PlayerProfilesTable.currentStreak],
                    freezes = it[PlayerProfilesTable.streakFreezes],
                )
            }
    }

    /**
     * Reserva el aviso de gamificación del día ANTES de enviarlo: true solo si
     * este usuario no tenía ninguno en [day] (índice único usuario+día).
     */
    open fun tryReservePush(userId: UUID, day: LocalDate, kind: String, now: LocalDateTime): Boolean = transaction {
        GamificationPushesTable.insertIgnore {
            it[GamificationPushesTable.userId] = userId
            it[sentOn] = day
            it[GamificationPushesTable.kind] = kind
            it[sentAt] = now
        }.insertedCount > 0
    }

    private fun scansJoin() =
        AttendanceRecordsTable.join(
            ConvocatoriesTable,
            JoinType.INNER,
            AttendanceRecordsTable.convocatoryId,
            ConvocatoriesTable.id,
        )

    /** Escaneo validado en [max(from, since), until) de un partido no cancelado. */
    private fun SqlExpressionBuilder.scanFilter(from: LocalDateTime, until: LocalDateTime, since: LocalDateTime): Op<Boolean> {
        val lower = if (since.isAfter(from)) since else from
        return (AttendanceRecordsTable.validated eq true) and
            (AttendanceRecordsTable.scannedAt greaterEq lower) and
            (AttendanceRecordsTable.scannedAt less until) and
            (ConvocatoriesTable.status neq CANCELLED)
    }

    private companion object {
        const val CANCELLED = "cancelled"
    }
}
