package com.eldraft.backend.service

import com.eldraft.backend.notifications.GamificationNotifier
import com.eldraft.backend.notifications.PushCopy
import com.eldraft.backend.notifications.PushText
import com.eldraft.backend.repository.LeagueMemberRecord
import com.eldraft.backend.repository.LeagueRepository
import com.eldraft.backend.repository.LeagueTableEntry
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/**
 * La zona de liga de un jugador: la celda ([key], ver [LeagueRules.cellOf]) y si
 * su centro cae en el área piloto ([inArea]; sin área, siempre true). Con
 * [inArea] false el jugador no entra a la liga (`outside_area` en el cliente).
 */
data class LeagueZone(val key: String, val inArea: Boolean)

/** Dónde está el jugador respecto a la liga de esta semana; [key] viaja al cliente. */
enum class LeagueStatus(val key: String) {
    /** Ya tiene grupo esta semana. */
    ACTIVE("active"),

    /** Todavía no sumó puntos esta semana. */
    NOT_JOINED("not_joined"),

    /** Sumó puntos pero aún no está en un grupo: entra en el próximo ciclo. */
    PENDING("pending"),

    /** Su zona cae fuera del área piloto: no entra a la liga. */
    OUTSIDE_AREA("outside_area"),
}

/** Una fila de la tabla del grupo, ya ordenada: [rank] empieza en 1. */
data class LeagueStandingView(
    val playerId: UUID,
    val name: String,
    val avatarUrl: String?,
    val points: Int,
    val rank: Int,
    val isMe: Boolean,
)

/** El último cierre del jugador. [seen]: la app ya lo celebró. */
data class LeagueResultView(
    val weekStart: LocalDate,
    val outcome: LeagueOutcome,
    val divisionBefore: LeagueDivision,
    val divisionAfter: LeagueDivision,
    val rank: Int?,
    val zoneName: String?,
    val seen: Boolean,
)

/**
 * GET /leagues/current. [division] es la del grupo si está activo; si no, la
 * vigente (la de su última semana cerrada, o Bronce). [promoteCount] y
 * [demoteCount] ya van ajustados a esa división (0 en Diamante / 0 en Bronce).
 * [standings] solo viene con [LeagueStatus.ACTIVE].
 */
data class LeagueCurrent(
    val status: LeagueStatus,
    val division: LeagueDivision,
    val today: LocalDate,
    val weekStart: LocalDate,
    val weekEnd: LocalDate,
    val zoneName: String?,
    val minMembers: Int,
    val promoteCount: Int,
    val demoteCount: Int,
    val standings: List<LeagueStandingView>,
    val lastResult: LeagueResultView?,
)

/**
 * El bloque de liga de "Tu temporada". [rank] y [members] solo con grupo
 * activo (si no, null y 0). [unseenOutcome]: `promoted` o `demoted` del último
 * cierre que la app todavía no celebró.
 */
data class SeasonLeague(
    val division: LeagueDivision,
    val status: LeagueStatus,
    val rank: Int?,
    val members: Int,
    val zoneName: String?,
    val unseenOutcome: LeagueOutcome?,
)

/**
 * Liga del barrio (capa 3d): la asignación de los jugadores a su grupo de la
 * semana, el cierre semanal (ascensos y descensos) y su aviso. Todo corre en el
 * ciclo de gamificación.
 *
 * Asignar es idempotente: un jugador ya ubicado esa semana deja de ser
 * candidato y `assign` no inserta dos veces (fila única jugador+semana).
 *
 * Cerrar es idempotente y retomable: cada grupo se cierra en una transacción
 * que no hace nada si ya estaba cerrado, así que una vuelta cortada a mitad
 * solo deja grupos enteros cerrados y la siguiente retoma los abiertos.
 */
class LeagueService(
    private val leagues: LeagueRepository,
    private val notifier: GamificationNotifier,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val rules: GameRules = GameRules.PRODUCTION,
) {
    private val log = LoggerFactory.getLogger(LeagueService::class.java)

    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    /**
     * Mete en un grupo de su zona y división a cada jugador con ficha que ya
     * sumó puntos esta semana y no tiene grupo. Si queda un grupo de una semana
     * anterior sin cerrar, no hace nada: la división de cada uno sale de ese
     * cierre. Devuelve cuántos asignó.
     */
    fun assignDue(): Int {
        val now = now()
        val week = SeasonCalendar.weekStartOf(now)
        if (leagues.hasUnclosedBefore(week)) return 0
        return assignWeek(week, now)
    }

    /**
     * Cierra, semana por semana y de la más antigua, los grupos abiertos de las
     * semanas que ya vencieron ([SeasonCalendar.isCloseDue]: lunes 00:05).
     *
     * Antes de cerrar una semana mete a los candidatos que le faltan (quien sumó
     * su primer punto después de la última vuelta), pero solo si ningún grupo de
     * esa semana cerró todavía: si alguno ya cerró, el cierre quedó a medias y no
     * se mete gente en grupos que se están cerrando.
     *
     * Si un grupo no se puede cerrar (lanza, o el repositorio dice que no), corta
     * ahí: ni el resto de la semana ni la siguiente, que hereda divisiones de
     * esta. La próxima vuelta retoma solo los abiertos. Devuelve cuántos grupos cerró.
     */
    fun closeDueWeeks(): Int {
        val now = now()
        var closed = 0
        for (week in leagues.openWeeks()) {
            if (!SeasonCalendar.isCloseDue(week, now)) break
            if (!leagues.hasClosed(week)) assignWeek(week, now)
            for (league in leagues.dueLeagues(week)) {
                val ranked = LeagueRules.rank(leagues.standings(league.id, week))
                val results = LeagueRules.close(ranked, league.division, rules)
                val points = ranked.associate { it.playerId to it.points }
                if (!leagues.closeLeague(league.id, results, points, now)) {
                    log.warn("No se cerró el grupo de liga ${league.id} (semana $week); se reintenta en la próxima vuelta")
                    return closed
                }
                closed++
            }
        }
        return closed
    }

    /**
     * Avisa a quien subió o bajó en un cierre de las últimas [PUSH_WINDOW]. En
     * horario silencioso no hace nada: el aviso sale en la primera vuelta tras
     * las 08:00 del lunes. Cada uno se intenta una sola vez: se marca antes de
     * enviar, y si el tope diario o FCM lo frenan, se pierde. Quien quedó igual
     * o en un grupo anulado no recibe aviso. Devuelve cuántos salieron.
     */
    fun sendResultPushes(): Int {
        val now = now()
        if (rules.isQuietHour(now)) return 0
        var sent = 0
        for (member in leagues.pendingPushes(now.minus(PUSH_WINDOW))) {
            val push = resultPush(member) ?: continue
            if (!leagues.markNotified(member.id, now)) continue
            if (notifier.trySend(member.playerId, push.kind, push.text, mapOf("division" to push.division.key))) sent++
        }
        return sent
    }

    private class ResultPush(val kind: String, val text: PushText, val division: LeagueDivision)

    /** El aviso de un ascenso o descenso; null si el resultado no lleva aviso. */
    private fun resultPush(member: LeagueMemberRecord): ResultPush? {
        val division = member.divisionAfter ?: return null
        val zone = member.league.zoneName
        return when (member.outcome) {
            LeagueOutcome.PROMOTED -> {
                val rank = member.finalRank ?: return null
                ResultPush(LEAGUE_PROMOTED, PushCopy.leaguePromoted(division, rank, zone), division)
            }
            LeagueOutcome.DEMOTED -> ResultPush(LEAGUE_DEMOTED, PushCopy.leagueDemoted(division, zone), division)
            else -> null
        }
    }

    /**
     * Mete a los candidatos de la semana [week] que no tienen grupo. Se salta a
     * quien no tiene partidos con puntos en la ventana de zona o cuya zona cae
     * fuera del área piloto. Devuelve cuántos asignó.
     */
    private fun assignWeek(week: LocalDate, now: LocalDateTime): Int {
        val from = LeagueRules.zoneWindowStart(now)
        // El nombre de una zona solo se usa al crear su grupo: uno por zona y vuelta basta.
        val names = HashMap<String, String?>()
        var assigned = 0
        for (playerId in leagues.candidatesToAssign(week)) {
            val zone = zoneOf(playerId, now) ?: continue
            if (!zone.inArea) continue
            val name = if (zone.key in names) {
                names[zone.key]
            } else {
                zoneName(zone.key, from).also { names[zone.key] = it }
            }
            val division = leagues.lastDivision(playerId, week) ?: LeagueDivision.BRONZE
            if (leagues.assign(playerId, week, zone.key, name, division, rules.leagueGroupMax, now)) assigned++
        }
        return assigned
    }

    /**
     * La zona del jugador si la liga se mirara en [now] (sus partidos con puntos
     * de la ventana de zona), o null si no tiene ninguno.
     */
    fun zoneOf(playerId: UUID, now: LocalDateTime = now()): LeagueZone? =
        zoneFor(leagues.pointMatches(playerId, LeagueRules.zoneWindowStart(now)), rules.leagueArea)

    /**
     * La liga del jugador esta semana. Con grupo: `active` y la tabla. Sin grupo
     * pero con puntos esta semana: `outside_area` si su zona cae fuera del área
     * piloto, y `pending` si cae dentro (entra en el próximo ciclo) o si no se
     * le pudo calcular zona (sin partidos con puntos en la ventana: se deja
     * `pending` y no `outside_area`, porque no se sabe que esté fuera). Sin
     * puntos: `not_joined`.
     */
    fun current(userId: UUID): LeagueCurrent {
        val now = now()
        val today = now.toLocalDate()
        val week = SeasonCalendar.weekStartOf(today)
        val membership = leagues.membership(userId, week)
        val status: LeagueStatus
        val division: LeagueDivision
        var standings = emptyList<LeagueStandingView>()
        if (membership != null) {
            status = LeagueStatus.ACTIVE
            division = membership.league.division
            standings = table(membership.league.id, week, userId)
        } else {
            division = leagues.lastDivision(userId, week) ?: LeagueDivision.BRONZE
            status = when {
                leagues.weekPoints(userId, week) <= 0 -> LeagueStatus.NOT_JOINED
                zoneOf(userId, now)?.inArea == false -> LeagueStatus.OUTSIDE_AREA
                else -> LeagueStatus.PENDING
            }
        }
        return LeagueCurrent(
            status = status,
            division = division,
            today = today,
            weekStart = week,
            weekEnd = SeasonCalendar.weekEndOf(week),
            zoneName = membership?.league?.zoneName,
            minMembers = rules.leagueMinMembers,
            promoteCount = if (division.up() == division) 0 else rules.leaguePromote,
            demoteCount = if (division.down() == division) 0 else rules.leagueDemote,
            standings = standings,
            lastResult = leagues.lastResult(userId)?.toView(),
        )
    }

    /** El resumen de liga para "Tu temporada". */
    fun summary(userId: UUID): SeasonLeague {
        val current = current(userId)
        val last = current.lastResult
        return SeasonLeague(
            division = current.division,
            status = current.status,
            rank = current.standings.firstOrNull { it.isMe }?.rank,
            members = current.standings.size,
            zoneName = current.zoneName,
            unseenOutcome = last?.takeIf {
                !it.seen && (it.outcome == LeagueOutcome.PROMOTED || it.outcome == LeagueOutcome.DEMOTED)
            }?.outcome,
        )
    }

    /**
     * La app ya celebró el resultado de [weekStart]. Solo cuenta el del propio
     * jugador y de una semana ya cerrada; cualquier otra cosa se ignora.
     */
    fun markResultSeen(userId: UUID, weekStart: LocalDate) {
        leagues.markSeen(userId, weekStart, now())
    }

    private fun table(leagueId: UUID, week: LocalDate, me: UUID): List<LeagueStandingView> {
        val entries = leagues.table(leagueId, week).associateBy { it.standing.playerId }
        return LeagueRules.rank(entries.values.map { it.standing }).mapIndexed { i, s ->
            val entry = entries.getValue(s.playerId)
            LeagueStandingView(s.playerId, entry.name, entry.avatarUrl, s.points, i + 1, s.playerId == me)
        }
    }

    private fun LeagueMemberRecord.toView(): LeagueResultView? {
        val outcome = outcome ?: return null
        return LeagueResultView(
            weekStart = weekStart,
            outcome = outcome,
            divisionBefore = league.division,
            divisionAfter = divisionAfter ?: league.division,
            rank = finalRank,
            zoneName = league.zoneName,
            seen = seenAt != null,
        )
    }

    private fun zoneName(zoneKey: String, from: LocalDateTime): String? {
        val bounds = LeagueRules.cellBounds(zoneKey) ?: return null
        return LeagueRules.zoneName(leagues.cellMatches(bounds, from))
    }

    companion object {
        /** `type` del push y `kind` de la reserva diaria. */
        const val LEAGUE_PROMOTED = "league_promoted"
        const val LEAGUE_DEMOTED = "league_demoted"

        /** Tras el cierre, cuánto tiempo puede todavía salir su aviso. */
        val PUSH_WINDOW: Duration = Duration.ofHours(24)

        /**
         * Zona de un jugador a partir de sus partidos con puntos ([matches], ya
         * filtrados por la ventana) y si el **centro** de esa celda cae en
         * [area] (null = sin límite). Se mira el centro y no los partidos para
         * que toda la celda quede dentro o fuera a la vez. null si no hay partidos.
         */
        fun zoneFor(matches: List<PointMatch>, area: GeoBox?): LeagueZone? {
            val key = LeagueRules.homeZone(matches) ?: return null
            val cell = LeagueRules.cellBounds(key) ?: return null
            val centerLat = (cell.minLat + cell.maxLat) / 2
            val centerLng = (cell.minLng + cell.maxLng) / 2
            return LeagueZone(key, LeagueRules.inArea(centerLat, centerLng, area))
        }
    }
}
