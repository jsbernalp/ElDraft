package com.eldraft.backend.service

import com.eldraft.backend.repository.PointRow
import com.eldraft.backend.repository.PointsMatchRecord
import com.eldraft.backend.repository.TrustPointsRepository
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.LocalDateTime
import java.util.UUID

/** Una línea de puntos de un partido: motivo (clave de [PointReason]) y puntos. */
data class MatchPointLine(val reason: String, val points: Int)

/**
 * Los puntos de un partido para quien lo mira. Con [status] PENDING, [lines] es
 * la proyección de lo que está "en juego"; en los demás estados, lo otorgado.
 * [validatedCount] / [minAttendees] alimentan el "Van N de 4" ([GameRules.minAttendees]).
 */
data class MatchPointsView(
    val status: MatchPointsStatus,
    val lines: List<MatchPointLine>,
    val validatedCount: Int,
    val minAttendees: Int,
)

/**
 * Liquida los puntos de confianza (capa 3a) y los muestra por partido.
 *
 * Dos repartos, ambos desde el Scheduler y ambos idempotentes (ver
 * [TrustPointsRepository.settleMatch]):
 *  1. Puntos base al cerrar la ventana del QR, con un margen de gracia para
 *     los escaneos en vuelo ([GameRules.settleDueAt]: inicio + 45 min + 1 min
 *     en producción): asistencia, llegar antes y organizar, con el mínimo de
 *     asistentes y el tope diario.
 *  2. Compañerismo a las 24 h del inicio ([GameRules.sportsmanshipDueAt]),
 *     solo a quien ya tiene puntos base en ese partido. Las notas que lleguen
 *     después no cambian nada.
 *
 * Nada anterior al lanzamiento (`points_since`) da puntos.
 */
class TrustPointsService(
    private val repo: TrustPointsRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val rules: GameRules = GameRules.PRODUCTION,
) {
    private val log = LoggerFactory.getLogger(TrustPointsService::class.java)

    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    /**
     * Liquida, en orden de inicio, los partidos con la ventana del QR cerrada.
     * Si uno falla se detiene ahí y lo retoma en la próxima vuelta: saltárselo
     * dejaría que un partido posterior del mismo día se llevara el tope.
     * Devuelve cuántos liquidó esta llamada.
     */
    fun settleDueMatches(): Int {
        val since = repo.pointsSince() ?: return 0
        val now = now()
        val due = repo.dueForSettlement(now.minus(rules.pointsSettleAfter), since)
            .filter { !it.scheduledAt.isBefore(since) && !now.isBefore(rules.settleDueAt(it.scheduledAt)) }
        var settled = 0
        for (m in due) {
            try {
                if (settleMatch(m, now)) settled++
            } catch (e: Exception) {
                log.warn("No se pudo liquidar el partido ${m.id}; se reintenta en la próxima vuelta: ${e.message}")
                break
            }
        }
        return settled
    }

    private fun settleMatch(m: PointsMatchRecord, now: LocalDateTime): Boolean {
        val attendees = repo.validatedAttendees(m.id)
        val date = m.scheduledAt.toLocalDate()
        val perDay = if (m.status == CANCELLED || attendees.distinctBy { it.playerId }.size < rules.minAttendees) {
            emptyMap()
        } else {
            attendees.map { it.playerId }.distinct().associateWith { repo.matchesWithBasePoints(it, date) }
        }
        val result = TrustPointsRules.matchAwards(m.facts(), attendees, perDay, rules)
        val week = SeasonCalendar.weekStartOf(now)
        val rows = result.awards.map { PointRow(it.playerId, it.reason, it.points, date, week, now) }
        return repo.settleMatch(m.id, rows, now)
    }

    /**
     * Reparte el compañerismo de los partidos liquidados que cumplieron su plazo.
     * Aquí no hay orden que proteger (no abre partidos nuevos para el tope), así
     * que un fallo solo salta ese partido.
     */
    fun settleDueSportsmanship(): Int {
        val since = repo.pointsSince() ?: return 0
        val now = now()
        val due = repo.dueForSportsmanship(now.minus(rules.sportsmanshipAfter), since)
            .filter {
                it.pointsSettledAt != null &&
                    !it.scheduledAt.isBefore(since) &&
                    !now.isBefore(rules.sportsmanshipDueAt(it.scheduledAt))
            }
        var settled = 0
        for (m in due) {
            try {
                val date = m.scheduledAt.toLocalDate()
                val week = SeasonCalendar.weekStartOf(now)
                val rows = repo.playersWithBasePoints(m.id).mapNotNull { playerId ->
                    val received = repo.sportsmanshipReceived(m.id, playerId)
                    val points = TrustPointsRules.sportsmanshipPoints(received.average, received.count, rules)
                    // El promedio queda guardado: es la foto de las 24 h con la que
                    // se evalúan Compañero de oro y el reto de Deportividad (3b).
                    if (points > 0) {
                        PointRow(playerId, PointReason.SPORTSMANSHIP, points, date, week, now, score = received.average)
                    } else {
                        null
                    }
                }
                if (repo.settleSportsmanship(m.id, rows, now)) settled++
            } catch (e: Exception) {
                log.warn("No se pudo repartir el compañerismo del partido ${m.id}: ${e.message}")
            }
        }
        return settled
    }

    /**
     * Los puntos del partido para [playerId], que ya escaneó. Null si el partido
     * es anterior al lanzamiento o si el jugador no tiene asistencia validada.
     */
    fun matchPoints(convocatoryId: UUID, playerId: UUID): MatchPointsView? {
        val since = repo.pointsSince() ?: return null
        val m = repo.findMatch(convocatoryId) ?: return null
        if (m.scheduledAt.isBefore(since)) return null
        val attendees = repo.validatedAttendees(convocatoryId)
        val count = attendees.distinctBy { it.playerId }.size

        if (m.status == CANCELLED) return view(MatchPointsStatus.CANCELLED, emptyList(), count)

        val mine = attendees.filter { it.playerId == playerId }.minByOrNull { it.scannedAt } ?: return null

        if (m.pointsSettledAt == null) {
            val projected = TrustPointsRules.baseLines(playerId == m.organizerId, mine.scannedAt, m.scheduledAt)
                .map { (reason, points) -> MatchPointLine(reason.key, points) }
            return view(MatchPointsStatus.PENDING, projected, count)
        }

        val lines = repo.pointsForMatch(convocatoryId, playerId).map { MatchPointLine(it.reason, it.points) }
        return when {
            lines.isNotEmpty() -> view(MatchPointsStatus.AWARDED, lines, count)
            count < rules.minAttendees -> view(MatchPointsStatus.NOT_ENOUGH_PLAYERS, emptyList(), count)
            // Escaneó, el partido llegó al mínimo y aun así no tiene puntos: el tope diario.
            else -> view(MatchPointsStatus.DAILY_CAP, emptyList(), count)
        }
    }

    private fun view(status: MatchPointsStatus, lines: List<MatchPointLine>, count: Int) =
        MatchPointsView(status, lines, count, minAttendees = rules.minAttendees)

    private companion object {
        const val CANCELLED = "cancelled"
    }
}
