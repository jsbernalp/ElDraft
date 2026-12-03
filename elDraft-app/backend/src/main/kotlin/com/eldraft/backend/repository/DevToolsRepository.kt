package com.eldraft.backend.repository

import com.eldraft.backend.db.tables.AttendanceRecordsTable
import com.eldraft.backend.db.tables.ConvocatoriesTable
import com.eldraft.backend.db.tables.GamificationMetaTable
import com.eldraft.backend.db.tables.GamificationPushesTable
import com.eldraft.backend.db.tables.LeagueMembersTable
import com.eldraft.backend.db.tables.LeaguesTable
import com.eldraft.backend.db.tables.OrganizerNoShowReportsTable
import com.eldraft.backend.db.tables.PlayerBadgesTable
import com.eldraft.backend.db.tables.PlayerCardsTable
import com.eldraft.backend.db.tables.PlayerNoShowMarksTable
import com.eldraft.backend.db.tables.PlayerProfilesTable
import com.eldraft.backend.db.tables.PostulationsTable
import com.eldraft.backend.db.tables.RatingsTable
import com.eldraft.backend.db.tables.StreakWeeksTable
import com.eldraft.backend.db.tables.TeamMembersTable
import com.eldraft.backend.db.tables.TeamPriorityInvitesTable
import com.eldraft.backend.db.tables.TeamsTable
import com.eldraft.backend.db.tables.TrustPointsTable
import com.eldraft.backend.db.tables.UsersTable
import com.eldraft.backend.db.tables.WeeklyClosuresTable
import com.eldraft.backend.db.tables.WeeklyQuestsTable
import org.jetbrains.exposed.sql.Column
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.Transaction
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.javatime.JavaLocalDateColumnType
import org.jetbrains.exposed.sql.javatime.JavaLocalDateTimeColumnType
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/**
 * Qué tablas mueve "pasar semana" (perfil de pruebas). Toda tabla de
 * `ALL_TABLES` con alguna columna de fecha o fecha-hora tiene que estar en una de
 * las dos listas: lo fija ShiftTablesTest, así que una tabla nueva obliga a decidir.
 */
object WeekShift {
    /**
     * Se mueven N×7 días hacia el pasado, todas sus columnas de fecha: los
     * partidos y todo lo que marca su ciclo (postulaciones, escaneos, notas,
     * no-shows, invitaciones del equipo) y toda la gamificación (puntos, racha,
     * cierres, avisos, insignias, retos, tarjetas, liga). Lo marcado se mueve junto con
     * lo que lo marca, así que nada se repite ni se pierde: una tarjeta conserva
     * su `counts_from` relativo a los partidos que la limpian.
     */
    val SHIFTED: List<Table> = listOf(
        ConvocatoriesTable,
        PostulationsTable,
        AttendanceRecordsTable,
        RatingsTable,
        OrganizerNoShowReportsTable,
        PlayerNoShowMarksTable,
        TeamPriorityInvitesTable,
        TrustPointsTable,
        StreakWeeksTable,
        WeeklyClosuresTable,
        GamificationPushesTable,
        PlayerBadgesTable,
        PlayerCardsTable,
        WeeklyQuestsTable,
        LeaguesTable,
        LeagueMembersTable,
    )

    /** No se mueven: sus fechas no deciden ninguna regla (alta, última ubicación, equipos). */
    val NOT_SHIFTED: List<Table> = listOf(
        UsersTable,
        PlayerProfilesTable,
        TeamsTable,
        TeamMembersTable,
    )

    /**
     * Desfase de la primera fase. Postgres revisa los índices únicos fila por fila
     * (`weekly_closures.week_start`, `streak_weeks`, `weekly_quests`,
     * `gamification_pushes`, `leagues`, `league_members`), así que un `UPDATE … - 7 días` directo choca a mitad
     * de camino con la fila de la semana anterior. Primero todo se va ~100 años
     * atrás (donde no hay nada) y luego vuelve.
     */
    const val PARKING_DAYS = 36_500

    /** Columnas de fecha o fecha-hora de [table], sacadas de los metadatos de Exposed. */
    fun dateColumns(table: Table): List<Column<*>> =
        table.columns.filter { it.columnType is JavaLocalDateColumnType || it.columnType is JavaLocalDateTimeColumnType }
}

/**
 * Acceso a datos de las herramientas del perfil de pruebas. Clase y métodos
 * `open` para los tests de servicio. Nada de esto se monta sin el perfil.
 */
open class DevToolsRepository {

    /**
     * "Pasar [weeks] semanas": resta weeks×7 días, en UNA transacción, a todas
     * las columnas de fecha de [WeekShift.SHIFTED] y a `points_since`, en dos
     * fases (ver [WeekShift.PARKING_DAYS]). Solo interpola enteros validados y
     * nombres sacados de Exposed. Devuelve cuántas filas movió.
     */
    open fun shiftWeeks(weeks: Int): Int {
        require(weeks in 1..MAX_WEEKS) { "weeks debe estar entre 1 y $MAX_WEEKS" }
        val days = weeks * 7
        return transaction {
            var rows = 0
            for (table in WeekShift.SHIFTED) {
                val columns = WeekShift.dateColumns(table)
                if (columns.isEmpty()) continue
                rows += table.selectAll().count().toInt()
                shift(table, columns, -(days + WeekShift.PARKING_DAYS))
                shift(table, columns, WeekShift.PARKING_DAYS)
            }
            shiftPointsSince(days.toLong())
            rows
        }
    }

    /** `UPDATE t SET c = c + n días, …` sobre todas las filas. [deltaDays] ya es un entero validado. */
    private fun Transaction.shift(table: Table, columns: List<Column<*>>, deltaDays: Int) {
        val sets = columns.joinToString(", ") { c ->
            val name = identity(c)
            when (c.columnType) {
                // date ± entero = date; timestamp ± interval = timestamp.
                is JavaLocalDateColumnType -> "$name = $name + ($deltaDays)"
                else -> "$name = $name + ($deltaDays * INTERVAL '1 day')"
            }
        }
        exec("UPDATE ${identity(table)} SET $sets")
    }

    /** `points_since` es texto ISO: se lee, se resta y se reescribe. */
    private fun shiftPointsSince(days: Long) {
        val current = GamificationMetaTable.selectAll()
            .where { GamificationMetaTable.key eq TrustPointsRepository.POINTS_SINCE_KEY }
            .singleOrNull()
            ?.get(GamificationMetaTable.value)
            ?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            ?: return
        GamificationMetaTable.update({ GamificationMetaTable.key eq TrustPointsRepository.POINTS_SINCE_KEY }) {
            it[value] = TrustPointsRepository.formatSince(current.minusDays(days))
        }
    }

    /** True si existe un usuario con [userId]. */
    open fun userExists(userId: UUID): Boolean = transaction {
        UsersTable.selectAll().where { UsersTable.id eq userId }.limit(1).any()
    }

    /**
     * Reemplaza en UNA transacción los retos de [playerId] en la semana
     * [weekStart] por [quests], recién asignados y sin completar. Los puntos de
     * retos ya otorgados esa semana se quedan.
     */
    open fun replaceQuests(playerId: UUID, weekStart: LocalDate, quests: List<QuestAssignment>, now: LocalDateTime) {
        transaction {
            WeeklyQuestsTable.deleteWhere {
                (WeeklyQuestsTable.playerId eq playerId) and (WeeklyQuestsTable.weekStart eq weekStart)
            }
            quests.forEach { q ->
                WeeklyQuestsTable.insert {
                    it[WeeklyQuestsTable.playerId] = playerId
                    it[WeeklyQuestsTable.weekStart] = weekStart
                    it[slot] = q.slot
                    it[questKey] = q.questKey
                    it[goal] = q.goal
                    it[points] = q.points
                    it[assignedAt] = now
                }
            }
        }
    }

    companion object {
        /** Tope de semanas por llamada a "pasar semana". */
        const val MAX_WEEKS = 8
    }
}
