package com.eldraft.backend.service

import com.eldraft.backend.notifications.FcmService
import com.eldraft.backend.notifications.OrganizerReleaseNotifier
import com.eldraft.backend.notifications.PushCopy
import com.eldraft.backend.notifications.ReleaseReason
import com.eldraft.backend.repository.ConvocatoryCreate
import com.eldraft.backend.repository.ConvocatoryRecord
import com.eldraft.backend.repository.ConvocatoryRepository
import com.eldraft.backend.repository.MyPostulationRecord
import com.eldraft.backend.repository.PostulationRepository
import com.eldraft.backend.repository.UserRepository
import com.eldraft.backend.websocket.NoopPinBroadcaster
import com.eldraft.backend.websocket.PinBroadcaster
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID
import org.slf4j.LoggerFactory

/**
 * El organizador ya organiza OTRA convocatoria a esa hora: bloqueo duro (no
 * tiene salida razonable cancelar a su propia gente al vuelo).
 */
class ConvocatoryConflict(message: String) : RuntimeException(message)
class ConvocatoryCancelForbidden(message: String) : RuntimeException(message)

/** Una postulación del organizador que choca con la convocatoria que quiere crear. */
data class ConflictingPostulation(val format: String, val scheduledAt: String)

/**
 * La convocatoria a crear choca con postulaciones del organizador (como
 * jugador). No es un bloqueo: el cliente puede reintentar con cancelConflicts
 * = true para crearla y cancelar esas postulaciones. Lleva la lista para que la
 * UI muestre qué se cancelará.
 */
class ConvocatoryScheduleConflict(
    val conflicts: List<ConflictingPostulation>,
) : RuntimeException("La convocatoria choca con ${conflicts.size} de tus postulaciones")

class ConvocatoryService(
    private val repository: ConvocatoryRepository,
    private val postulations: PostulationRepository,
    private val users: UserRepository,
    private val fcm: FcmService,
    /** Radio (en km) para notificar a jugadores cercanos. Configurable. */
    private val nearbyRadiusKm: Double,
    private val lifecycle: MatchLifecycle,
    private val notifier: NearbyNotifier = NearbyNotifier(users, fcm, nearbyRadiusKm),
    private val broadcaster: PinBroadcaster = NoopPinBroadcaster,
    private val teamPriority: TeamPriorityHooks = NoTeamPriorityHooks,
    private val rules: GameRules = GameRules.PRODUCTION,
    private val cards: CardHooks = NoCardHooks,
    private val releases: OrganizerReleaseNotifier =
        OrganizerReleaseNotifier(postulations, repository, users, fcm, teamPriority),
) {
    private val log = LoggerFactory.getLogger(ConvocatoryService::class.java)

    /**
     * Crea una convocatoria tras validar los campos. Sin equipo nace pública: avisa
     * a los jugadores cercanos y emite el pin. Con equipo nace `team_only`: solo
     * avisa a los miembros activos y NO se publica hasta que se abra.
     */
    fun create(input: ConvocatoryCreate): ConvocatoryRecord {
        validate(input)
        val data = teamPriority.prepareCreate(input)

        // Choque con otra convocatoria que ya organiza: bloqueo duro.
        if (organizingConflictExists(data.organizerId, data.scheduledAt)) {
            throw ConvocatoryConflict("Ya tienes otra convocatoria a esa hora")
        }

        // Choque con sus postulaciones (como jugador): requiere confirmación.
        // Si no la dio (cancelConflicts=false), devolvemos la lista para que la
        // UI le avise; si la dio, creamos y cancelamos esas postulaciones.
        val conflicts = conflictingPostulations(data.organizerId, data.scheduledAt)
        if (conflicts.isNotEmpty() && !data.cancelConflicts) {
            throw ConvocatoryScheduleConflict(
                conflicts.map { ConflictingPostulation(it.convocatory.format, it.convocatory.scheduledAt) },
            )
        }

        val created = repository.create(data)

        // Tras crear (con confirmación), cancela las postulaciones en conflicto.
        conflicts.forEach { p ->
            postulations.updateStatus(p.id, "cancelled")
            // Libera su cupo en la convocatoria de la que se retira (si era con equipo).
            teamPriority.onPostulationReleased(p.convocatory.id, p.id, declineInvite = true)
            // Al organizador de ESA convocatoria, ya liberado el cupo (si ocupaba uno).
            releases.notify(
                p.convocatory.id, p.id, data.organizerId,
                wasApproved = p.status == "approved", reason = ReleaseReason.OWN_CONVOCATORY,
            )
            val copy = PushCopy.postulationCancelledByOwnConvocatory(p.convocatory.format)
            fcm.sendToToken(
                token = users.getFcmToken(data.organizerId),
                title = copy.title,
                body = copy.body,
                data = mapOf(
                    "type" to "postulation_cancelled",
                    "convocatoryId" to p.convocatory.id.toString(),
                    "postulationId" to p.id.toString(),
                ),
            )
        }
        if (created.teamId != null) {
            teamPriority.startPriority(created)
        } else {
            notifier.notify(
                c = created,
                text = PushCopy.newConvocatory(created.format),
                type = "new_convocatory",
            )
            // No le reenvíes el pin a su propio mapa.
            broadcaster.newPin(created, slots = created.slotsNeeded, excludeUserId = data.organizerId.toString())
        }
        return teamPriority.decorate(created, forOrganizer = true)
    }

    /**
     * Detalle de una convocatoria. Antes de responder evalúa si la ventana del
     * equipo ya venció (por si el scheduler se atrasó). Los conteos de respuestas
     * solo se rellenan si [viewerId] es el organizador.
     */
    fun getById(id: UUID, viewerId: UUID? = null): ConvocatoryRecord? {
        teamPriority.maybeOpen(id)
        val c = repository.findById(id) ?: return null
        return teamPriority.decorate(c, forOrganizer = viewerId != null && viewerId == c.organizerId)
    }

    /**
     * Convocatorias del organizador: las que aún no han terminado, más las
     * terminadas en las que todavía le queda algo por hacer (declarar o corregir la
     * asistencia, o calificar). Ver [MatchLifecycle]: antes no se retiraba
     * ninguna nunca y la lista crecía sin fin.
     */
    fun getMine(organizerId: UUID): List<ConvocatoryRecord> {
        val now = LocalDateTime.now()
        var records = repository.findByOrganizer(organizerId)
        // Lectura defensiva: si una ventana ya venció, se abre antes de mostrarla.
        val opened = records.filter { it.status == "team_only" }.map { teamPriority.maybeOpen(it.id) }
        if (opened.any { it }) records = repository.findByOrganizer(organizerId)
        return records
            .filter { c ->
                val scheduled = parseSchedule(c.scheduledAt)
                // Sin fecha parseable no hay forma de saber si terminó: se deja,
                // que sobre una tarjeta es mejor que esconder un partido que sí
                // se juega.
                    ?: return@filter true
                !lifecycle.isOver(scheduled, now) || lifecycle.organizerHasPending(c.id, organizerId, now)
            }
            // Para que la card deje de ofrecer "Ya llegué" a quien ya llegó.
            .map { teamPriority.decorate(it, forOrganizer = true) }
            .map {
                it.copy(
                    attended = lifecycle.hasAttended(it.id, organizerId),
                    attendanceRecord = lifecycle.attendanceRecord(it.id, now).key,
                    canRate = lifecycle.canRate(it.id, organizerId),
                )
            }
    }

    /**
     * Cancela una convocatoria. Solo el organizador puede hacerlo y únicamente
     * antes de que empiece. Si faltan [GameRules.cancelPenaltyMinutes] minutos o
     * menos y hay jugadores aprobados, se registra una penalización en el perfil
     * del organizador.
     * Notifica a todos los jugadores aprobados.
     */
    fun cancel(convocatoryId: UUID, callerId: UUID, reason: String) {
        require(reason.isNotBlank()) { "El motivo de cancelación es obligatorio" }

        val convocatory = repository.findById(convocatoryId)
            ?: throw NoSuchElementException("Convocatoria no encontrada")

        if (convocatory.organizerId != callerId) {
            throw ConvocatoryCancelForbidden("Solo el organizador puede cancelar la convocatoria")
        }
        if (convocatory.status !in listOf("active", "full", "team_only")) {
            throw ConvocatoryCancelForbidden("La convocatoria no se puede cancelar en estado '${convocatory.status}'")
        }

        val scheduledAt = parseSchedule(convocatory.scheduledAt)
            ?: throw IllegalStateException("Fecha de la convocatoria inválida")
        val now = LocalDateTime.now()

        if (!scheduledAt.isAfter(now)) {
            throw ConvocatoryCancelForbidden("No se puede cancelar un partido que ya comenzó")
        }

        // Penalización si cancela con poca anticipación (20 minutos o menos en
        // producción) y hay al menos un jugador aprobado.
        val approvedPlayers = postulations.findByConvocatory(convocatoryId)
            .filter { it.status == "approved" }

        val minutesLeft = Duration.between(now, scheduledAt).toMinutes()
        if (minutesLeft <= rules.cancelPenaltyMinutes && approvedPlayers.isNotEmpty()) {
            try {
                users.incrementCancelPenalty(callerId)
                log.info("Penalización registrada al organizador $callerId por cancelación tardía (${minutesLeft}min antes)")
            } catch (e: Exception) {
                log.warn("No se pudo registrar penalización al organizador $callerId: ${e.message}")
            }
            // Amarilla con la misma regla que la penalización. El hook no lanza.
            cards.onLateCancel(callerId, convocatoryId)
        }

        // Cancelar la convocatoria en BD
        repository.cancel(convocatoryId, reason)
        // Las invitaciones del equipo que seguían vivas ya no tienen a qué responder.
        teamPriority.onCancel(convocatoryId)
        // El pin solo existe si la convocatoria llegó a publicarse.
        if (convocatory.teamId == null || convocatory.publishedAt != null) {
            broadcaster.pinClosed(convocatory, excludeUserId = callerId.toString())
        }

        // Cancelar todas las postulaciones pendientes y aprobadas
        // Los pendientes se calculan antes del update masivo: después ya no lo son.
        val live = postulations.findByConvocatory(convocatoryId)
            .filter { it.status in listOf("pending", "approved") }
        val pendingPlayers = live.filter { it.status == "pending" }
        live.forEach { postulations.updateStatus(it.id, "cancelled") }

        // Notificar a los jugadores aprobados
        approvedPlayers.forEach { p ->
            val token = users.getFcmToken(p.playerId) ?: return@forEach
            val copy = PushCopy.convocatoryCancelled(convocatory.format, convocatory.scheduledAt)
            fcm.sendToToken(
                token = token,
                title = copy.title,
                body = copy.body,
                data = mapOf(
                    "type" to "convocatory_cancelled",
                    "convocatoryId" to convocatoryId.toString(),
                ),
            )
        }

        // Los pendientes también se quedan sin partido: aviso propio, con el id de su postulación.
        pendingPlayers.forEach { p ->
            val token = users.getFcmToken(p.playerId) ?: return@forEach
            val copy = PushCopy.postulationCancelledByConvocatory(convocatory.format, convocatory.scheduledAt)
            fcm.sendToToken(
                token = token,
                title = copy.title,
                body = copy.body,
                data = mapOf(
                    "type" to "postulation_cancelled",
                    "convocatoryId" to convocatoryId.toString(),
                    "postulationId" to p.id.toString(),
                ),
            )
        }

        log.info(
            "Convocatoria $convocatoryId cancelada por $callerId. Motivo: $reason. " +
                "Aprobados notificados: ${approvedPlayers.size}. Pendientes notificados: ${pendingPlayers.size}",
        )
    }

    fun getNearby(
        lat: Double,
        lng: Double,
        radiusMeters: Double,
        excludeOrganizerId: UUID? = null,
    ): List<ConvocatoryRecord> {
        require(lat in -90.0..90.0) { "Latitud fuera de rango" }
        require(lng in -180.0..180.0) { "Longitud fuera de rango" }
        require(radiusMeters in 1.0..50_000.0) { "El radio debe estar entre 1 y 50000 metros" }
        // Las de equipo traen sus cupos libres: el total engañaría en el pin.
        return repository.findNearby(lat, lng, radiusMeters, excludeOrganizerId)
            .map { teamPriority.decorate(it, forOrganizer = false) }
    }

    /**
     * Reenvía (best-effort) el push a los jugadores cercanos de cada convocatoria
     * activa que aún no tiene postulantes. Pensado para un scheduler periódico:
     * en cuanto alguien se postula (o la convocatoria vence), deja de aparecer en
     * la consulta y el recordatorio se detiene solo. Devuelve cuántas se recordaron.
     */
    fun sendRemindersForPendingConvocatories(): Int {
        val pending = try {
            repository.findActiveWithoutPostulations()
        } catch (e: Exception) {
            log.warn("No se pudieron obtener convocatorias pendientes para recordatorio: ${e.message}")
            return 0
        }
        if (pending.isEmpty()) return 0
        pending.forEach { c ->
            notifier.notify(
                c = c,
                text = PushCopy.convocatoryReminder(c.format),
                type = "convocatory_reminder",
            )
        }
        log.info("Recordatorio: reenviado a jugadores cercanos de ${pending.size} convocatorias sin postulantes.")
        return pending.size
    }

    /**
     * True si el organizador ya tiene OTRA convocatoria activa y futura cuyo
     * horario se solapa con [scheduledAt]. Si el horario no parsea, no bloquea.
     */
    private fun organizingConflictExists(organizerId: UUID, scheduledAt: String): Boolean {
        val newStart = parseSchedule(scheduledAt) ?: return false
        val now = LocalDateTime.now()
        return repository.findByOrganizer(organizerId).any { c ->
            parseSchedule(c.scheduledAt)?.let { it.isAfter(now) && rules.overlaps(it, newStart) } == true
        }
    }

    /**
     * Postulaciones VIGENTES del organizador (pendientes o aprobadas como
     * jugador) que se solapan con [scheduledAt]. Son las que se cancelarían al
     * crear la convocatoria (previa confirmación del usuario).
     */
    private fun conflictingPostulations(organizerId: UUID, scheduledAt: String): List<MyPostulationRecord> {
        val newStart = parseSchedule(scheduledAt) ?: return emptyList()
        return postulations.findByPlayer(organizerId).filter { p ->
            (p.status == "pending" || p.status == "approved") &&
                parseSchedule(p.convocatory.scheduledAt)?.let { rules.overlaps(it, newStart) } == true
        }
    }

    private fun validate(data: ConvocatoryCreate) {
        require(data.lat in -90.0..90.0) { "Latitud fuera de rango" }
        require(data.lng in -180.0..180.0) { "Longitud fuera de rango" }
        require(data.positionSlots.isNotEmpty()) { "Debe pedir al menos una posición" }
        require(data.positionSlots.all { it.position.isNotBlank() }) { "Cada posición debe tener nombre" }
        require(data.positionSlots.all { it.slots >= 1 }) { "Cada posición necesita al menos 1 cupo" }
        val positions = data.positionSlots.map { it.position }
        require(positions.size == positions.toSet().size) { "No se permiten posiciones repetidas" }
        require(data.positionSlots.sumOf { it.slots } in 1..30) { "El total de cupos debe estar entre 1 y 30" }
        require(data.format.isNotBlank()) { "El formato es obligatorio" }
        require(data.ambiente.isNotBlank()) { "El ambiente es obligatorio" }
        require(data.fee >= 0.0) { "La cuota no puede ser negativa" }
    }
}
