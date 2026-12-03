package com.eldraft.backend.service

import com.eldraft.backend.notifications.FcmService
import com.eldraft.backend.notifications.OrganizerReleaseNotifier
import com.eldraft.backend.notifications.ReleaseReason
import com.eldraft.backend.repository.ConvocatoryRecord
import com.eldraft.backend.repository.ConvocatoryRepository
import com.eldraft.backend.repository.MyPostulationRecord
import com.eldraft.backend.repository.PostulationRecord
import com.eldraft.backend.repository.PostulationRepository
import com.eldraft.backend.repository.UserRepository
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID

/** Errores de dominio de postulaciones (las rutas los mapean a HTTP). */
class PostulationConflict(message: String) : RuntimeException(message)
class PostulationForbidden(message: String) : RuntimeException(message)
class PostulationNotFound(message: String) : RuntimeException(message)
class PostulationWithdrawForbidden(message: String) : RuntimeException(message)

/**
 * Resultado de aprobar: la postulación más lo que la app necesita para celebrar.
 *
 * - [slotsLeft]: cupos libres con la fórmula de [SlotMath.freeByPosition]
 *   (aprobados restan; también las pendientes de miembros del equipo que
 *   quedaron de antes de que el "Voy" entrara aprobado).
 * - [filledMatch]: esta aprobación cambió el estado (no estaba aprobada) y con
 *   ella los cupos libres contando SOLO aprobados quedaron en 0.
 */
data class ApprovalResult(
    val record: PostulationRecord,
    val slotsLeft: Int,
    val filledMatch: Boolean,
)

/**
 * Lógica de postulaciones (El Draft, lado jugador y organizador):
 * postularse, listar postulantes y aprobar/rechazar (la decisión en sí la
 * aplica [PostulationDecider]).
 *
 * Las notificaciones push (FcmService) son best-effort: si fallan o están
 * deshabilitadas, la acción principal se completa igual.
 */
class PostulationService(
    private val postulations: PostulationRepository,
    private val convocatories: ConvocatoryRepository,
    private val users: UserRepository,
    private val fcm: FcmService,
    private val lifecycle: MatchLifecycle,
    private val teamPriority: TeamPriorityHooks = NoTeamPriorityHooks,
    private val rules: GameRules = GameRules.PRODUCTION,
    private val cards: CardHooks = NoCardHooks,
) {
    private val creator = PostulationCreator(postulations, convocatories, users, fcm, rules)
    private val releases = OrganizerReleaseNotifier(postulations, convocatories, users, fcm, teamPriority)
    private val decider = PostulationDecider(postulations, convocatories, users, fcm, teamPriority, rules, releases)

    /**
     * Un jugador se postula a una convocatoria.
     * Reglas: la convocatoria debe existir y estar activa, el jugador no puede
     * ser el organizador, y no puede postularse dos veces.
     */
    fun apply(convocatoryId: UUID, playerId: UUID, position: String): PostulationRecord =
        creator.create(convocatoryId, playerId, position, allowTeamOnly = false)

    /**
     * Postulaciones del jugador: las de partidos que aún no han terminado, más
     * las de partidos terminados en los que todavía le queda algo por hacer
     * (calificar, o reportar que el organizador no llegó).
     *
     * De un partido terminado solo puede quedar algo pendiente si lo aprobaron:
     * una postulación rechazada, retirada o que nunca se resolvió no deja nada
     * que hacer, y se retira de la lista al terminar el partido. Antes no se
     * filtraba nada y se acumulaban todas desde siempre.
     */
    fun getMyPostulations(playerId: UUID): List<MyPostulationRecord> {
        val now = LocalDateTime.now()
        return postulations.findByPlayer(playerId).filter { p ->
            // Una postulación muerta no lleva a ningún sitio, aunque el partido
            // sea mañana: cubre las tres formas de morir —el organizador canceló,
            // el jugador se retiró, o chocaba de horario con otra a la que
            // entró—. Se mira también el estado de la convocatoria por si una
            // cancelación quedó a medias: lo que importa es que el partido no va.
            if (p.status == "cancelled" || p.convocatory.status == "cancelled") return@filter false

            val scheduled = parseSchedule(p.convocatory.scheduledAt) ?: return@filter true
            if (!lifecycle.isOver(scheduled, now)) return@filter true
            p.status == "approved" && lifecycle.playerHasPending(p.convocatory.id, playerId, now)
        }
            // Para que la card deje de ofrecer "Ya llegué" a quien ya llegó.
            .map {
                it.copy(
                    attended = lifecycle.hasAttended(it.convocatory.id, playerId),
                    attendanceRecord = lifecycle.attendanceRecord(it.convocatory.id, now).key,
                    canRate = lifecycle.canRate(it.convocatory.id, playerId),
                )
            }
    }

    /** Lista los postulantes de una convocatoria. Solo el organizador puede verlos. */
    fun getApplicants(convocatoryId: UUID, requesterId: UUID): List<PostulationRecord> {
        val convocatory = convocatories.findById(convocatoryId)
            ?: throw PostulationNotFound("Convocatoria no encontrada")
        if (convocatory.organizerId != requesterId) {
            throw PostulationForbidden("Solo el organizador puede ver los postulantes")
        }
        return postulations.findByConvocatory(convocatoryId)
    }

    /**
     * Aprueba la postulación y calcula los cupos que quedan. Solo el organizador
     * puede decidir; las reglas de aprobar viven en [PostulationDecider].
     */
    fun approve(postulationId: UUID, requesterId: UUID): ApprovalResult {
        val (postulation, convocatory) = loadForOrganizer(postulationId, requesterId)
        return decider.approve(postulation, convocatory, notifyPlayer = true)
    }

    fun reject(postulationId: UUID, requesterId: UUID): PostulationRecord {
        val (postulation, convocatory) = loadForOrganizer(postulationId, requesterId)
        return decider.reject(postulation, convocatory)
    }

    /**
     * El jugador retira su propia postulación. Solo se puede si aún está
     * pendiente o aprobada, y antes de que comience el partido.
     * Penalización si retira con menos de [GameRules.withdrawPenaltyMinutes]
     * minutos de anticipación (1 hora en producción) y estaba aprobado.
     */
    fun withdraw(postulationId: UUID, callerId: UUID) {
        val postulation = postulations.findById(postulationId)
            ?: throw PostulationNotFound("Postulación no encontrada")

        if (postulation.playerId != callerId) {
            throw PostulationWithdrawForbidden("Solo puedes retirar tus propias postulaciones")
        }
        if (postulation.status !in listOf("pending", "approved")) {
            throw PostulationWithdrawForbidden("No puedes retirar una postulación en estado '${postulation.status}'")
        }

        val convocatory = convocatories.findById(postulation.convocatoryId)
            ?: throw PostulationNotFound("Convocatoria no encontrada")

        val scheduledAt = parseSchedule(convocatory.scheduledAt)
            ?: throw IllegalStateException("Fecha del partido inválida")
        val now = LocalDateTime.now()

        if (!scheduledAt.isAfter(now)) {
            throw PostulationWithdrawForbidden("No puedes retirarte de un partido que ya comenzó")
        }
        // Se puede escanear al llegar, antes de la hora de inicio: sin esto,
        // alguien que ya está en la cancha podría retirarse igual y quedaría
        // registrado como asistente de un partido del que se borró.
        if (lifecycle.hasAttended(postulation.convocatoryId, callerId)) {
            throw PostulationWithdrawForbidden("Ya registraste tu asistencia a este partido")
        }

        // Penalización si se retira con poca anticipación y estaba aprobado.
        if (postulation.status == "approved") {
            val minutesLeft = Duration.between(now, scheduledAt).toMinutes()
            if (minutesLeft < rules.withdrawPenaltyMinutes) {
                try {
                    users.incrementCancelPenalty(callerId)
                } catch (e: Exception) {
                    // best-effort
                }
                // Amarilla con la misma regla que la penalización. El hook no lanza.
                cards.onLateWithdraw(callerId, postulation.convocatoryId)
            }
        }

        postulations.updateStatus(postulationId, "cancelled")
        // Libera su cupo: en team_only la invitación vuelve a declined; ya abierta,
        // puede tocar publicar.
        teamPriority.onPostulationReleased(convocatory.id, postulationId, declineInvite = true)

        // Notifica al organizador (best-effort). Ya liberado el cupo, para que
        // "quedan N" lo cuente.
        releases.notify(
            convocatory.id, postulationId, callerId,
            wasApproved = postulation.status == "approved", reason = ReleaseReason.WITHDREW,
        )
    }

    /** Carga postulación y convocatoria y verifica que quien decide es el organizador. */
    private fun loadForOrganizer(postulationId: UUID, requesterId: UUID): Pair<PostulationRecord, ConvocatoryRecord> {
        val postulation = postulations.findById(postulationId)
            ?: throw PostulationNotFound("Postulación no encontrada")
        val convocatory = convocatories.findById(postulation.convocatoryId)
            ?: throw PostulationNotFound("Convocatoria no encontrada")
        if (convocatory.organizerId != requesterId) {
            throw PostulationForbidden("Solo el organizador puede decidir la postulación")
        }
        return postulation to convocatory
    }
}
