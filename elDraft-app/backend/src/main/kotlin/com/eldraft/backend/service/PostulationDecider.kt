package com.eldraft.backend.service

import com.eldraft.backend.notifications.FcmService
import com.eldraft.backend.notifications.OrganizerReleaseNotifier
import com.eldraft.backend.notifications.PushCopy
import com.eldraft.backend.notifications.ReleaseReason
import com.eldraft.backend.repository.ConvocatoryRecord
import com.eldraft.backend.repository.ConvocatoryRepository
import com.eldraft.backend.repository.PostulationRecord
import com.eldraft.backend.repository.PostulationRepository
import com.eldraft.backend.repository.UserRepository
import java.util.UUID
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Aprueba o rechaza una postulación aplicando las reglas de siempre, SIN mirar
 * quién lo pide: eso lo verifica quien llama. Vive aparte de [PostulationService]
 * por la misma razón que [PostulationCreator]: [TeamPriorityService] aprueba solo
 * el "Voy" de un miembro del equipo y no puede depender de PostulationService
 * (que ya depende de él vía [TeamPriorityHooks]: sería un ciclo).
 *
 * Las notificaciones push son best-effort.
 *
 * Aprobar tiene dos formas: [approve] escribe y avisa de una vez (el organizador
 * aprobando a mano), y [approveDeferred] solo escribe y devuelve los efectos
 * (pushes y ganchos sobre OTRAS convocatorias) para correrlos después del commit,
 * cuando quien llama aprueba dentro de una transacción con bloqueo.
 */
class PostulationDecider(
    private val postulations: PostulationRepository,
    private val convocatories: ConvocatoryRepository,
    private val users: UserRepository,
    private val fcm: FcmService,
    private val teamPriority: TeamPriorityHooks,
    private val rules: GameRules = GameRules.PRODUCTION,
    private val releases: OrganizerReleaseNotifier =
        OrganizerReleaseNotifier(postulations, convocatories, users, fcm, teamPriority),
) {

    /**
     * Aprueba y calcula los cupos que quedan. No escribe `status='full'` ni
     * bloquea aprobaciones de más: solo informa.
     *
     * [notifyPlayer] = false omite la push `postulation_approved` (el "Voy" del
     * equipo: el jugador ya ve en pantalla que entró). La push de choque de
     * horario (`postulation_cancelled`) sale igual.
     */
    fun approve(postulation: PostulationRecord, convocatory: ConvocatoryRecord, notifyPlayer: Boolean): ApprovalResult {
        val approval = approveDeferred(postulation, convocatory, notifyPlayer)
        approval.runAfterCommit()
        return approval.result
    }

    /**
     * Como [approve], pero sin efectos fuera de la base de datos de ESTA
     * convocatoria: solo cambia estados (la aprobada y las pendientes del jugador
     * que chocan de horario). Si algo lanza, quien llama deshace la transacción y
     * no salió ninguna push. Las pushes y los ganchos de liberación de cupo de las
     * otras convocatorias quedan en [DeferredApproval.afterCommit].
     */
    fun approveDeferred(
        postulation: PostulationRecord,
        convocatory: ConvocatoryRecord,
        notifyPlayer: Boolean,
    ): DeferredApproval {
        val effects = mutableListOf<() -> Unit>()
        val decision = decide(postulation, convocatory, "approved", notifyPlayer, effects)
        val all = postulations.findByConvocatory(convocatory.id)
        val slots = convocatory.positionSlots
        val slotsLeft = SlotMath.freeSlots(slots, all, teamPriority.teamPlayers(convocatory.id))
        // "¡Partido completo!" solo en la aprobación que cierra el último cupo:
        // antes quedaban libres y ahora no. Así no se celebra al aprobar de más
        // sobre un partido ya lleno, ni cuando position_slots no parsea (sin
        // cupos, antes y después dan 0).
        val before = all.map { if (it.id == decision.updated.id) it.copy(status = decision.previousStatus) else it }
        val filledMatch = SlotMath.freeApprovedOnly(slots, before) > 0 &&
            SlotMath.freeApprovedOnly(slots, all) == 0
        val result = ApprovalResult(
            record = decision.updated,
            slotsLeft = slotsLeft,
            filledMatch = filledMatch,
        )
        return DeferredApproval(result, effects)
    }

    fun reject(postulation: PostulationRecord, convocatory: ConvocatoryRecord): PostulationRecord {
        val effects = mutableListOf<() -> Unit>()
        val updated = decide(postulation, convocatory, "rejected", notifyPlayer = true, effects).updated
        effects.forEach { it() }
        return updated
    }

    /**
     * Idempotente sobre el mismo estado. Devuelve también el estado ANTERIOR
     * (el de [postulation], leído antes de actualizar), que decide si aprobar
     * llenó el partido.
     */
    private fun decide(
        postulation: PostulationRecord,
        convocatory: ConvocatoryRecord,
        newStatus: String,
        notifyPlayer: Boolean,
        effects: MutableList<() -> Unit>,
    ): Decision {
        postulations.updateStatus(postulation.id, newStatus)
        val updated = postulations.findById(postulation.id)
            ?: throw PostulationNotFound("Postulación no encontrada tras actualizar")

        // Al aprobar: el jugador ya no puede estar en otro partido a esa hora,
        // así que se cancelan automáticamente sus demás postulaciones PENDIENTES
        // que se solapen con el horario recién aprobado.
        if (newStatus == "approved") {
            cancelConflictingPending(updated.playerId, convocatory.scheduledAt, exclude = postulation.id, effects)
        }
        // Rechazar libera el cupo: si ya está abierta y no se había publicado, se
        // publica ahora. (En team_only la invitación sigue aceptada: ya respondió.)
        if (newStatus == "rejected") {
            effects += { teamPriority.onPostulationReleased(convocatory.id, postulation.id, declineInvite = false) }
        }

        // Notifica al jugador la decisión (best-effort).
        if (notifyPlayer) effects += {
            val (title, body) = PushCopy.postulationDecision(newStatus, convocatory.format)
            fcm.sendToToken(
                token = users.getFcmToken(updated.playerId),
                title = title,
                body = body,
                data = mapOf(
                    "type" to "postulation_$newStatus",
                    "convocatoryId" to updated.convocatoryId.toString(),
                    "postulationId" to updated.id.toString(),
                ),
            )
        }
        return Decision(previousStatus = postulation.status, updated = updated, convocatory = convocatory)
    }

    private data class Decision(
        val previousStatus: String,
        val updated: PostulationRecord,
        val convocatory: ConvocatoryRecord,
    )

    /**
     * Marca como "cancelled" las postulaciones PENDIENTES del jugador que se
     * solapen con [approvedSchedule] (excluyendo [exclude], la recién aprobada).
     * Aquí solo se cambia el estado; liberar el cupo en esa otra convocatoria
     * (que puede abrirla) y la push van a [effects].
     */
    private fun cancelConflictingPending(
        playerId: UUID,
        approvedSchedule: String,
        exclude: UUID,
        effects: MutableList<() -> Unit>,
    ) {
        val approvedStart = parseSchedule(approvedSchedule) ?: return
        postulations.findByPlayer(playerId)
            .filter { it.id != exclude && it.status == "pending" }
            .filter { parseSchedule(it.convocatory.scheduledAt)?.let { s -> rules.overlaps(s, approvedStart) } == true }
            .forEach { conflicting ->
                postulations.updateStatus(conflicting.id, "cancelled")
                effects += {
                    teamPriority.onPostulationReleased(conflicting.convocatory.id, conflicting.id, declineInvite = true)
                }
                // Solo cancela pendientes: no ocupaban cupo (wasApproved = false).
                effects += {
                    releases.notify(
                        conflicting.convocatory.id, conflicting.id, playerId,
                        wasApproved = false, reason = ReleaseReason.APPROVED_ELSEWHERE,
                    )
                }
                effects += {
                    val copy = PushCopy.postulationCancelledByApproval(conflicting.convocatory.format)
                    fcm.sendToToken(
                        token = users.getFcmToken(playerId),
                        title = copy.title,
                        body = copy.body,
                        data = mapOf(
                            "type" to "postulation_cancelled",
                            "convocatoryId" to conflicting.convocatory.id.toString(),
                            "postulationId" to conflicting.id.toString(),
                        ),
                    )
                }
            }
    }
}

/**
 * Una aprobación ya escrita cuyos efectos externos esperan al commit. Cada
 * efecto es best-effort: si uno falla se registra y siguen los demás (la
 * aprobación ya quedó guardada y no se deshace por una push).
 */
class DeferredApproval(
    val result: ApprovalResult,
    private val afterCommit: List<() -> Unit>,
) {
    fun runAfterCommit() {
        afterCommit.forEach { effect ->
            try {
                effect()
            } catch (e: Exception) {
                log.warn("Efecto posterior a una aprobación falló: ${e.message}")
            }
        }
    }

    private companion object {
        val log: Logger = LoggerFactory.getLogger(DeferredApproval::class.java)
    }
}
