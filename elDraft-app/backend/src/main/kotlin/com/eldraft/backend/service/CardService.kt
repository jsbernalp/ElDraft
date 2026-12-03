package com.eldraft.backend.service

import com.eldraft.backend.repository.BadgeRepository
import com.eldraft.backend.repository.CardRecord
import com.eldraft.backend.repository.CardRepository
import com.eldraft.backend.repository.TrustPointsRepository
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.LocalDateTime
import java.util.UUID

/**
 * Lo que los services del ciclo del partido avisan a las tarjetas. Es una
 * interfaz para que [ConvocatoryService], [PostulationService],
 * [AttendanceDeclarationService] y [NoShowService] sigan construyéndose sin
 * ella (default [NoCardHooks]). Ninguna implementación lanza: una tarjeta que no
 * se pudo emitir nunca tumba la acción que la originó.
 */
interface CardHooks {
    /** El organizador canceló tarde (la misma regla que su penalización): amarilla. */
    fun onLateCancel(organizerId: UUID, convocatoryId: UUID)

    /** Un aprobado se retiró tarde (la misma regla que su penalización): amarilla. */
    fun onLateWithdraw(playerId: UUID, convocatoryId: UUID)

    /**
     * El organizador dejó [absentIds] como el conjunto COMPLETO de ausentes del
     * partido (puede ser vacío): roja a cada uno; la de quien ya no está se revoca.
     */
    fun onAbsencesDeclared(convocatoryId: UUID, scheduledAt: LocalDateTime, absentIds: Set<UUID>)

    /** Hubo consenso de que el organizador no llegó: roja para él y se revocan las ausencias que declaró. */
    fun onOrganizerNoShow(convocatoryId: UUID, organizerId: UUID, scheduledAt: LocalDateTime)
}

object NoCardHooks : CardHooks {
    override fun onLateCancel(organizerId: UUID, convocatoryId: UUID) = Unit
    override fun onLateWithdraw(playerId: UUID, convocatoryId: UUID) = Unit
    override fun onAbsencesDeclared(convocatoryId: UUID, scheduledAt: LocalDateTime, absentIds: Set<UUID>) = Unit
    override fun onOrganizerNoShow(convocatoryId: UUID, organizerId: UUID, scheduledAt: LocalDateTime) = Unit
}

/**
 * Tarjetas (capa 3c). Amarilla: cancelación tardía del organizador o retiro
 * tardío de un aprobado; empieza a contar al emitirse. Roja: ausencia declarada
 * por el organizador o consenso de que el organizador no llegó; empieza a contar
 * en el inicio del partido. Se limpian con partidos verificados ([CardRules]),
 * sin guardar nada: se calcula al leer. No bloquean nada y no mandan push.
 *
 * Sin retroactividad: sin `points_since`, o con `counts_from` anterior a él, no
 * se emite (la misma clave de la capa 3a).
 *
 * La roja de una ausencia sigue a la marca: si se quita, se revoca
 * (`revoked_at`); si se vuelve a marcar, se restaura la MISMA fila y conserva
 * `seen_at`, así que la app no la vuelve a mostrar como nueva.
 */
class CardService(
    private val cards: CardRepository,
    private val badges: BadgeRepository,
    private val points: TrustPointsRepository,
    private val rules: GameRules,
    private val clock: Clock = Clock.systemDefaultZone(),
) : CardHooks {
    private val log = LoggerFactory.getLogger(CardService::class.java)

    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    override fun onLateCancel(organizerId: UUID, convocatoryId: UUID) =
        guard("la amarilla por cancelación tardía del partido $convocatoryId") {
            val now = now()
            issue(organizerId, convocatoryId, CardReason.LATE_CANCEL, issuedAt = now, countsFrom = now)
        }

    override fun onLateWithdraw(playerId: UUID, convocatoryId: UUID) =
        guard("la amarilla por retiro tardío de $playerId en el partido $convocatoryId") {
            val now = now()
            issue(playerId, convocatoryId, CardReason.LATE_WITHDRAW, issuedAt = now, countsFrom = now)
        }

    override fun onAbsencesDeclared(convocatoryId: UUID, scheduledAt: LocalDateTime, absentIds: Set<UUID>) =
        guard("las rojas por ausencia del partido $convocatoryId") {
            val now = now()
            val existing = cards.byOrigin(convocatoryId, CardReason.NO_SHOW)
            // Quitar una marca revoca siempre, aunque ya no se pudiera emitir.
            val unmarked = existing.filter { it.playerId !in absentIds && it.revokedAt == null }.map { it.id }
            if (unmarked.isNotEmpty()) cards.setRevoked(unmarked, now)

            if (absentIds.isEmpty() || !canIssue(scheduledAt)) return@guard
            val byPlayer = existing.associateBy { it.playerId }
            val remarked = absentIds.mapNotNull { byPlayer[it] }.filter { it.revokedAt != null }.map { it.id }
            if (remarked.isNotEmpty()) cards.setRevoked(remarked, null)
            (absentIds - byPlayer.keys).forEach { playerId ->
                cards.insertIgnore(playerId, convocatoryId, CardReason.NO_SHOW, issuedAt = now, countsFrom = scheduledAt)
            }
        }

    override fun onOrganizerNoShow(convocatoryId: UUID, organizerId: UUID, scheduledAt: LocalDateTime) =
        guard("la roja del organizador $organizerId en el partido $convocatoryId") {
            val now = now()
            // Si el organizador no llegó, las ausencias que declaró no valen.
            val declared = cards.byOrigin(convocatoryId, CardReason.NO_SHOW).filter { it.revokedAt == null }.map { it.id }
            if (declared.isNotEmpty()) cards.setRevoked(declared, now)
            issue(organizerId, convocatoryId, CardReason.ORGANIZER_NO_SHOW, issuedAt = now, countsFrom = scheduledAt)
        }

    /** Las tarjetas activas de [playerId] (ni limpias ni revocadas), la más antigua primero. */
    fun active(playerId: UUID): List<CardStanding> = pending(playerId, cards.active(playerId))

    /**
     * Los colores de las tarjetas activas de cada jugador, la más antigua
     * primero. Solo aparecen los que tienen alguna. Una consulta para todas las
     * tarjetas y otra de partidos por cada jugador que tenga tarjetas.
     */
    fun activeColors(playerIds: Collection<UUID>): Map<UUID, List<CardColor>> {
        if (playerIds.isEmpty()) return emptyMap()
        return cards.activeFor(playerIds.toSet())
            .groupBy { it.playerId }
            .mapValues { (playerId, mine) -> pending(playerId, mine).map { it.card.reason.color } }
            .filterValues { it.isNotEmpty() }
    }

    /** Marca vistas las tarjetas [ids] de [playerId]. Los ids mal formados o de otro jugador se ignoran. */
    fun markSeen(playerId: UUID, ids: List<String>): Int {
        val parsed = ids.mapNotNullTo(linkedSetOf()) { runCatching { UUID.fromString(it.trim()) }.getOrNull() }
        if (parsed.isEmpty()) return 0
        return cards.markSeen(playerId, parsed, now())
    }

    /** Las que siguen sin limpiar entre [mine]. Solo consulta partidos si hay alguna no revocada. */
    private fun pending(playerId: UUID, mine: List<CardRecord>): List<CardStanding> {
        val live = mine.filter { it.revokedAt == null }
        if (live.isEmpty()) return emptyList()
        val matches = badges.verifiedMatches(playerId, live.minOf { it.countsFrom })
        return CardRules.standings(live, matches, rules).filter { it.clearedBy == null }
    }

    private fun issue(
        playerId: UUID,
        convocatoryId: UUID,
        reason: CardReason,
        issuedAt: LocalDateTime,
        countsFrom: LocalDateTime,
    ) {
        if (!canIssue(countsFrom)) return
        cards.insertIgnore(playerId, convocatoryId, reason, issuedAt, countsFrom)
    }

    /** Sin retroactividad: hace falta `points_since` y que [countsFrom] no sea anterior a él. */
    private fun canIssue(countsFrom: LocalDateTime): Boolean {
        val since = points.pointsSince() ?: return false
        return !countsFrom.isBefore(since)
    }

    private inline fun guard(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            log.warn("No se pudo registrar $what: ${e.message}")
        }
    }
}
