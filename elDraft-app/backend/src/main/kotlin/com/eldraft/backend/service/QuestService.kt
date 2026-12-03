package com.eldraft.backend.service

import com.eldraft.backend.repository.BadgeRepository
import com.eldraft.backend.repository.PointRow
import com.eldraft.backend.repository.QuestAssignment
import com.eldraft.backend.repository.QuestRepository
import com.eldraft.backend.repository.TrustPointsRepository
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/**
 * Un reto de la semana para mostrar. [key] tal cual está guardada; [progress]
 * va acotado a [goal] (y es la meta si ya se completó).
 */
data class QuestView(
    val tier: QuestTier,
    val key: String,
    val goal: Int,
    val progress: Int,
    val points: Int,
    val completedAt: LocalDateTime?,
)

/**
 * Retos de la semana (capa 3b): tres por jugador, uno por nivel.
 *
 * La asignación es determinista ([QuestRules.assign]), así que leer no escribe:
 * GET /me/season la calcula si todavía no hay filas. Se guarda la primera vez
 * que un partido evalúa retos esa semana ([evaluate], desde [BadgeService]).
 *
 * Un partido cuenta en la semana de su primer escaneo, y solo para los retos de
 * esa semana: un reto de una semana pasada ya no se completa con partidos
 * nuevos. El de Deportividad se decide a las 24 h, así que puede completarse el
 * lunes para la semana anterior; sus puntos cuentan en la semana en que se
 * otorgan.
 */
class QuestService(
    private val repo: QuestRepository,
    private val badges: BadgeRepository,
    private val points: TrustPointsRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    /**
     * Los 3 retos de [userId] en la semana [weekStart], en orden fácil, media,
     * difícil, con su avance. No escribe nada.
     */
    fun questsFor(userId: UUID, weekStart: LocalDate): List<QuestView> {
        val since = points.pointsSince()
        val history = since?.let { s -> badges.verifiedMatches(userId, s).filter { !it.scheduledAt.isBefore(s) } }.orEmpty()
        val stored = repo.assigned(userId, weekStart).associateBy { it.slot }
        // Lo guardado manda; el nivel que no esté guardado se muestra calculado
        // (normalmente es todo una cosa o la otra: se guarda en una transacción).
        return QuestRules.assign(userId, weekStart).map { computed ->
            val q = stored[computed.tier.key]
            val key = q?.questKey ?: computed.key
            val goal = q?.goal ?: computed.goal
            val completedAt = q?.completedAt
            val raw = QuestKey.fromKey(key)?.let { QuestRules.progress(it, history, weekStart) } ?: 0
            QuestView(
                tier = computed.tier,
                key = key,
                goal = goal,
                progress = if (completedAt != null) goal else raw.coerceIn(0, goal),
                points = q?.points ?: QuestRules.points(computed.tier),
                completedAt = completedAt,
            )
        }
    }

    /**
     * Completa los retos de [playerId] que [match] cierra en el reparto [stage].
     * [history] son sus partidos verificados hasta [match] inclusive (orden
     * cronológico). Guarda la asignación de la semana si no estaba. Idempotente:
     * un reto ya completo no vuelve a sumar ([QuestRepository.complete]).
     * Devuelve cuántos completó esta llamada.
     */
    fun evaluate(
        playerId: UUID,
        history: List<VerifiedMatch>,
        match: VerifiedMatch,
        stage: EvaluationStage,
        now: LocalDateTime = LocalDateTime.now(clock),
    ): Int {
        val week = SeasonCalendar.weekStartOf(match.firstScanAt)
        repo.ensureAssigned(playerId, week, assignment(playerId, week), now)
        var completed = 0
        for (q in repo.assigned(playerId, week)) {
            if (q.completedAt != null) continue
            val key = QuestKey.fromKey(q.questKey) ?: continue
            val tier = QuestTier.fromKey(q.slot) ?: continue
            if (key.family.stage != stage) continue
            if (QuestRules.progress(key, history, week) < q.goal) continue
            val row = PointRow(
                playerId = playerId,
                reason = PointReason.forQuest(tier),
                points = q.points,
                matchDate = match.scheduledAt.toLocalDate(),
                weekStart = SeasonCalendar.weekStartOf(now),
                awardedAt = now,
            )
            if (repo.complete(q.id, match.convocatoryId, row, now)) completed++
        }
        return completed
    }

    private fun assignment(playerId: UUID, weekStart: LocalDate): List<QuestAssignment> =
        QuestRules.assign(playerId, weekStart).map {
            QuestAssignment(slot = it.tier.key, questKey = it.key, goal = it.goal, points = QuestRules.points(it.tier))
        }
}
