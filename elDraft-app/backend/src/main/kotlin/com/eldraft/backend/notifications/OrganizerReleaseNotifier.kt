package com.eldraft.backend.notifications

import com.eldraft.backend.repository.ConvocatoryRepository
import com.eldraft.backend.repository.PostulationRepository
import com.eldraft.backend.repository.UserRepository
import com.eldraft.backend.service.SlotMath
import com.eldraft.backend.service.TeamPriorityHooks
import java.util.UUID
import org.slf4j.LoggerFactory

/** Por qué una postulación dejó de contar en una convocatoria. */
enum class ReleaseReason {
    /** El jugador la retiró. */
    WITHDREW,

    /** Se canceló sola: lo aprobaron en otro partido a la misma hora. */
    APPROVED_ELSEWHERE,

    /** Se canceló sola: el jugador creó su propia convocatoria a esa hora. */
    OWN_CONVOCATORY,
}

/**
 * Avisa al organizador (`postulation_withdrawn`) de que una postulación se
 * liberó. Best-effort: no lanza nunca.
 *
 * Se construye a mano, como [com.eldraft.backend.service.PostulationDecider], y
 * no en Koin: depende de [TeamPriorityHooks], que a su vez depende de quien lo
 * usa (ciclo).
 *
 * Quien llama lo invoca DESPUÉS de cambiar el estado de la postulación: con
 * [wasApproved] los cupos se calculan sobre lo que quedó ya liberado.
 */
open class OrganizerReleaseNotifier(
    private val postulations: PostulationRepository,
    private val convocatories: ConvocatoryRepository,
    private val users: UserRepository,
    private val fcm: FcmService,
    private val teamPriority: TeamPriorityHooks,
) {
    private val log = LoggerFactory.getLogger(OrganizerReleaseNotifier::class.java)

    open fun notify(
        convocatoryId: UUID,
        postulationId: UUID,
        playerId: UUID,
        wasApproved: Boolean,
        reason: ReleaseReason,
    ) {
        try {
            val convocatory = convocatories.findById(convocatoryId) ?: return
            val slotsLeft = if (wasApproved) {
                SlotMath.freeSlots(
                    convocatory.positionSlots,
                    postulations.findByConvocatory(convocatoryId),
                    teamPriority.teamPlayers(convocatoryId),
                )
            } else {
                null
            }
            val playerName = users.findById(playerId)?.name ?: "Un jugador"
            val copy = when (reason) {
                ReleaseReason.WITHDREW ->
                    if (slotsLeft != null) PushCopy.postulationWithdrawnApproved(playerName, convocatory.format, slotsLeft)
                    else PushCopy.postulationWithdrawnPending(playerName, convocatory.format)
                ReleaseReason.APPROVED_ELSEWHERE ->
                    PushCopy.postulationReleasedByClash(playerName, convocatory.format, ownConvocatory = false, slotsLeft = slotsLeft)
                ReleaseReason.OWN_CONVOCATORY ->
                    PushCopy.postulationReleasedByClash(playerName, convocatory.format, ownConvocatory = true, slotsLeft = slotsLeft)
            }
            fcm.sendToToken(
                token = users.getFcmToken(convocatory.organizerId),
                title = copy.title,
                body = copy.body,
                data = mapOf(
                    "type" to "postulation_withdrawn",
                    "convocatoryId" to convocatoryId.toString(),
                    "postulationId" to postulationId.toString(),
                ),
            )
        } catch (e: Exception) {
            log.warn("No se pudo avisar al organizador de la liberación: ${e.message}")
        }
    }
}
