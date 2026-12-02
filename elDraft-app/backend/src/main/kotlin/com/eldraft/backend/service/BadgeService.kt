package com.eldraft.backend.service

import com.eldraft.backend.notifications.GamificationNotifier
import com.eldraft.backend.notifications.PushCopy
import com.eldraft.backend.repository.BadgeMatchRecord
import com.eldraft.backend.repository.BadgeRepository
import com.eldraft.backend.repository.EarnedBadgeRecord
import com.eldraft.backend.repository.TrustPointsRepository
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.LocalDateTime
import java.util.UUID

/** Una insignia del catálogo para quien la mira. [progress] va acotado a [goal]. */
data class BadgeView(
    val key: BadgeKey,
    val goal: Int,
    val progress: Int,
    val earned: Boolean,
    val earnedAt: LocalDateTime?,
    val convocatoryId: UUID?,
    val seen: Boolean,
)

/** Cómo quedan las insignias de un partido para quien lo mira; [key] viaja al cliente. */
enum class MatchBadgesStatus(val key: String) {
    /** Aún no se evalúan: [MatchBadgesView.keys] son las "en juego" si el partido llega a 4. */
    PENDING("pending"),
    /** Ya se evaluó: [MatchBadgesView.keys] son las que se ganaron con este partido. */
    AWARDED("awarded"),
}

data class MatchBadgesView(val status: MatchBadgesStatus, val keys: List<BadgeKey>)

/** Lo que "Tu temporada" muestra de las insignias. [unseen]: ganadas sin celebrar, la más antigua primero. */
data class SeasonBadges(val earned: Int, val total: Int, val unseen: List<BadgeKey>)

/**
 * Insignias (capa 3b): las evalúa después de cada reparto de puntos, junto con
 * los retos de la semana, y las muestra.
 *
 * Dos evaluaciones, ambas desde el Scheduler y ambas retomables con su marcador
 * en la convocatoria (`badges_settled_at`, `sportsmanship_badges_settled_at`):
 *  1. Tras la liquidación de puntos base (inicio + 46 min): todas menos
 *     Compañero de oro, y los retos de jugar, llegar antes y cancha nueva.
 *  2. Tras el compañerismo (inicio + 24 h): Compañero de oro y el reto de
 *     Deportividad, con la nota guardada en ese reparto.
 *
 * Solo cuentan partidos verificados (los que dieron puntos base), así que la
 * anti-trampa y la falta de retroactividad son las de la capa 3a.
 */
class BadgeService(
    private val badges: BadgeRepository,
    private val points: TrustPointsRepository,
    private val quests: QuestService,
    private val notifier: GamificationNotifier,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val rules: GameRules = GameRules.PRODUCTION,
) {
    private val log = LoggerFactory.getLogger(BadgeService::class.java)

    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    /** Insignias y retos de los partidos con los puntos base ya liquidados. Devuelve cuántos partidos marcó. */
    fun evaluateDue(): Int = evaluate(EvaluationStage.BASE)

    /** Compañero de oro y reto de Deportividad de los partidos con el compañerismo repartido. */
    fun evaluateDueSportsmanship(): Int = evaluate(EvaluationStage.SPORTSMANSHIP)

    /**
     * Recorre, en orden de inicio, los partidos pendientes de [stage]. Por cada
     * jugador con puntos base en el partido: otorga lo que alcanzó con su
     * historial HASTA ese partido (así cada insignia queda con el partido en que
     * llegó a la meta, también al ponerse al día), completa sus retos y al final
     * marca el partido. Todo es idempotente, así que un reinicio a mitad repite
     * sin duplicar. Si un partido falla se registra y se sigue con el siguiente.
     *
     * Los avisos salen al final, uno por jugador con lo que ESTA llamada insertó
     * (ya guardado): un reinicio no repite avisos, y un aviso que no sale (tope
     * diario, horario silencioso) no se aplaza: la app la celebra al entrar.
     */
    private fun evaluate(stage: EvaluationStage): Int {
        val since = points.pointsSince() ?: return 0
        val now = now()
        val due = when (stage) {
            EvaluationStage.BASE -> badges.dueForBadges(since)
            EvaluationStage.SPORTSMANSHIP -> badges.dueForSportsmanshipBadges(since)
        }.filter { !it.scheduledAt.isBefore(since) }

        val won = linkedMapOf<UUID, MutableSet<BadgeKey>>()
        var settled = 0
        for (m in due) {
            try {
                evaluateMatch(m, stage, since, now, won)
                if (badges.markSettled(m.id, stage, now)) settled++
            } catch (e: Exception) {
                log.warn("No se pudieron evaluar las insignias del partido ${m.id} ($stage); se reintenta en la próxima vuelta: ${e.message}")
            }
        }
        won.forEach { (playerId, keys) ->
            if (keys.isEmpty()) return@forEach
            val ordered = BadgeKey.entries.filter { it in keys }
            notifier.trySend(playerId, BADGE_EARNED, PushCopy.badgeEarned(ordered.map { it.pushName }))
        }
        return settled
    }

    private fun evaluateMatch(
        m: BadgeMatchRecord,
        stage: EvaluationStage,
        since: LocalDateTime,
        now: LocalDateTime,
        won: MutableMap<UUID, MutableSet<BadgeKey>>,
    ) {
        for (playerId in points.playersWithBasePoints(m.id)) {
            val history = historyUpTo(playerId, since, m.id) ?: continue
            val match = history.last()
            val already = earnedKeys(badges.earned(playerId))
            val reached = BadgeRules.earned(history, rules).filter { it.stage == stage && it !in already }
            if (reached.isNotEmpty()) {
                val inserted = badges.award(playerId, reached, m.id, now)
                if (inserted.isNotEmpty()) won.getOrPut(playerId) { linkedSetOf() } += inserted
            }
            quests.evaluate(playerId, history, match, stage, now)
        }
    }

    /**
     * Los partidos verificados del jugador hasta [convocatoryId] inclusive, en
     * orden cronológico. Null si ese partido no está entre los verificados.
     */
    private fun historyUpTo(playerId: UUID, since: LocalDateTime, convocatoryId: UUID): List<VerifiedMatch>? {
        val all = badges.verifiedMatches(playerId, since)
            .filter { !it.scheduledAt.isBefore(since) }
            .sortedWith(BadgeRules.CHRONOLOGICAL)
        val index = all.indexOfFirst { it.convocatoryId == convocatoryId }
        return if (index < 0) null else all.subList(0, index + 1)
    }

    /** Las 9 insignias en el orden del catálogo, con avance y la meta efectiva del perfil. */
    fun badges(userId: UUID): List<BadgeView> {
        val since = points.pointsSince()
        val history = since?.let { s -> badges.verifiedMatches(userId, s).filter { !it.scheduledAt.isBefore(s) } }.orEmpty()
        val earned = badges.earned(userId).associateBy { it.key }
        return BadgeKey.entries.map { key ->
            val e = earned[key.key]
            val goal = rules.badgeGoal(key)
            BadgeView(
                key = key,
                goal = goal,
                progress = if (e != null) goal else BadgeRules.progress(key, history, rules).coerceIn(0, goal),
                earned = e != null,
                earnedAt = e?.earnedAt,
                convocatoryId = e?.convocatoryId,
                seen = e?.seenAt != null,
            )
        }
    }

    /** Las claves ganadas por [userId], la más antigua primero (franja del Cromo). */
    fun earnedKeys(userId: UUID): List<BadgeKey> =
        badges.earned(userId).mapNotNull { BadgeKey.fromKey(it.key) }.distinct()

    /** Conteo y ganadas sin celebrar, para "Tu temporada". */
    fun seasonBadges(userId: UUID): SeasonBadges {
        val earned = badges.earned(userId).mapNotNull { r -> BadgeKey.fromKey(r.key)?.let { it to r } }
        return SeasonBadges(
            earned = earned.size,
            total = BadgeKey.entries.size,
            unseen = earned.filter { it.second.seenAt == null }.map { it.first },
        )
    }

    /**
     * Marca celebradas las [keys] de [userId]. Las claves que no están en el
     * catálogo se ignoran; una lista vacía es un error del cliente.
     */
    fun markSeen(userId: UUID, keys: List<String>) {
        require(keys.isNotEmpty()) { "Indica qué insignias ya se vieron" }
        val known = keys.mapNotNull { BadgeKey.fromKey(it) }.toSet()
        if (known.isNotEmpty()) badges.markSeen(userId, known, now())
    }

    /**
     * Las insignias del partido para [userId], que ya escaneó. Mientras no se
     * evalúe: las que ganaría si el partido llega a 4 asistencias (proyección,
     * sin tope diario). Ya evaluado: las que ganó con él. Null si el partido es
     * anterior al lanzamiento, está cancelado o el jugador no escaneó.
     */
    fun matchBadges(convocatoryId: UUID, userId: UUID): MatchBadgesView? {
        val since = points.pointsSince() ?: return null
        val m = badges.findMatch(convocatoryId) ?: return null
        if (m.scheduledAt.isBefore(since) || m.status == CANCELLED) return null

        if (m.badgesSettledAt != null) return awarded(convocatoryId, userId)
        if (m.pointsSettledAt != null && points.pointsForMatch(convocatoryId, userId).none { it.reason in BASE_KEYS }) {
            // Liquidado sin puntos base para él (menos de 4 o tope diario): no gana nada.
            return MatchBadgesView(MatchBadgesStatus.AWARDED, emptyList())
        }

        val candidate = badges.candidateMatch(convocatoryId, userId) ?: return null
        val history = badges.verifiedMatches(userId, since).filter { !it.scheduledAt.isBefore(since) }
        val already = earnedKeys(badges.earned(userId))
        val inPlay = BadgeRules.unlockedBy(history, candidate, rules) - already
        return MatchBadgesView(MatchBadgesStatus.PENDING, BadgeKey.entries.filter { it in inPlay })
    }

    private fun awarded(convocatoryId: UUID, userId: UUID): MatchBadgesView {
        val keys = badges.earned(userId)
            .filter { it.convocatoryId == convocatoryId }
            .mapNotNull { BadgeKey.fromKey(it.key) }
            .toSet()
        return MatchBadgesView(MatchBadgesStatus.AWARDED, BadgeKey.entries.filter { it in keys })
    }

    private fun earnedKeys(records: List<EarnedBadgeRecord>): Set<BadgeKey> =
        records.mapNotNull { BadgeKey.fromKey(it.key) }.toSet()

    companion object {
        /** `type` del push y `kind` de la reserva diaria. */
        const val BADGE_EARNED = "badge_earned"

        private const val CANCELLED = "cancelled"
        private val BASE_KEYS = PointReason.BASE.map { it.key }.toSet()
    }
}
