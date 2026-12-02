package com.eldraft.backend.service

import com.eldraft.backend.notifications.FcmService
import com.eldraft.backend.notifications.PushText
import com.eldraft.backend.repository.ConvocatoryCreate
import com.eldraft.backend.repository.ConvocatoryRecord
import com.eldraft.backend.repository.ConvocatoryRepository
import com.eldraft.backend.repository.MyPostulationRecord
import com.eldraft.backend.repository.NearbyPlayer
import com.eldraft.backend.repository.PositionSlot
import com.eldraft.backend.repository.PostulationRecord
import com.eldraft.backend.repository.PostulationRepository
import com.eldraft.backend.repository.PriorityResponse
import com.eldraft.backend.repository.TeamMemberRecord
import com.eldraft.backend.repository.TeamMemberStatus
import com.eldraft.backend.repository.TeamPriorityInviteRecord
import com.eldraft.backend.repository.TeamPriorityInviteRepository
import com.eldraft.backend.repository.TeamRecord
import com.eldraft.backend.repository.TeamRepository
import com.eldraft.backend.repository.UserRecord
import com.eldraft.backend.repository.UserRepository
import com.eldraft.backend.websocket.PinBroadcaster
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Convocatoria con prioridad para un equipo, con repos en memoria (sin BD). Los
 * repos fingen las mismas garantías que el SQL real: `markOpened` y
 * `markPublished` son transiciones condicionales, así que contar sus efectos
 * (pushes, pines) comprueba la idempotencia.
 */
class TeamPriorityServiceTest {

    private val bogota = ZoneId.of("America/Bogota")
    // Hora real: PostulationService/ConvocatoryService miran LocalDateTime.now() para
    // 'ya comenzó', así que el partido (now0 + 5 h) debe quedar en el futuro de verdad.
    private val now0 = LocalDateTime.now().withNano(0)
    private var now = now0
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = bogota
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = now.atZone(bogota).toInstant()
    }

    private val organizerId = UUID.randomUUID()
    private val teamId = UUID.randomUUID()
    private val members = List(3) { UUID.randomUUID() }

    // ── Fakes ────────────────────────────────────────────────────────────────

    private class MemConvocatories : ConvocatoryRepository() {
        val rows = mutableMapOf<UUID, ConvocatoryRecord>()

        /** Foto de los repos en memoria; devuelve cómo restaurarla (el rollback). */
        var snapshot: () -> (() -> Unit) = { {} }
        var locks = 0

        /** Finge la transacción del SQL real: si el bloque lanza, se deshace todo. */
        override fun <T> withRowLock(id: UUID, block: () -> T): T {
            locks++
            val restore = snapshot()
            return try {
                block()
            } catch (e: Throwable) {
                restore()
                throw e
            }
        }
        override fun create(data: ConvocatoryCreate): ConvocatoryRecord {
            val c = ConvocatoryRecord(
                id = UUID.randomUUID(), organizerId = data.organizerId, lat = 6.2, lng = -75.5,
                addressText = null, slotsNeeded = data.positionSlots.sumOf { it.slots },
                positionRequired = "Varias", positionSlots = data.positionSlots, fee = 0.0,
                format = data.format, ambiente = data.ambiente,
                status = if (data.teamId != null) "team_only" else "active",
                scheduledAt = data.scheduledAt, teamId = data.teamId, teamName = "Los del martes",
                teamWindowEndsAt = data.teamWindowEndsAt?.toString(),
            )
            rows[c.id] = c
            return c
        }
        override fun findById(id: UUID) = rows[id]
        override fun findByOrganizer(organizerId: UUID) =
            rows.values.filter { it.organizerId == organizerId && it.status in listOf("active", "team_only") }
        override fun markOpened(id: UUID, now: LocalDateTime): Boolean {
            val c = rows[id] ?: return false
            if (c.status != "team_only") return false
            rows[id] = c.copy(status = "active", openedAt = now.toString())
            return true
        }
        override fun markPublished(id: UUID, now: LocalDateTime): Boolean {
            val c = rows[id] ?: return false
            if (c.status != "active" || c.publishedAt != null) return false
            rows[id] = c.copy(publishedAt = now.toString())
            return true
        }
        override fun findTeamOnlyDue(now: LocalDateTime) = rows.values.filter {
            it.status == "team_only" && it.teamWindowEndsAt?.let(LocalDateTime::parse)?.let { e -> !e.isAfter(now) } == true
        }
        override fun findTeamOnlyByTeam(teamId: UUID) =
            rows.values.filter { it.status == "team_only" && it.teamId == teamId }
        override fun cancel(id: UUID, reason: String): Boolean {
            val c = rows[id] ?: return false
            rows[id] = c.copy(status = "cancelled")
            return true
        }
        override fun findNearby(lat: Double, lng: Double, radiusMeters: Double, excludeOrganizerId: UUID?) =
            rows.values.filter { it.status == "active" && (it.teamId == null || it.publishedAt != null) }
    }

    private class MemPostulations(private val convs: MemConvocatories) : PostulationRepository() {
        val rows = mutableMapOf<UUID, PostulationRecord>()
        override fun create(convocatoryId: UUID, playerId: UUID, position: String): PostulationRecord? {
            if (rows.values.any { it.convocatoryId == convocatoryId && it.playerId == playerId }) return null
            val p = PostulationRecord(UUID.randomUUID(), convocatoryId, playerId, position, "pending", "now", null)
            rows[p.id] = p
            return p
        }
        override fun findById(id: UUID) = rows[id]
        override fun findByConvocatory(convocatoryId: UUID) =
            rows.values.filter { it.convocatoryId == convocatoryId && it.status != "cancelled" }
        override fun findByPlayer(playerId: UUID): List<MyPostulationRecord> =
            rows.values.filter { it.playerId == playerId }.mapNotNull { p ->
                convs.findById(p.convocatoryId)?.let { MyPostulationRecord(p.id, p.status, it) }
            }
        override fun updateStatus(id: UUID, status: String): Boolean {
            failUpdateStatus?.let { throw it }
            val p = rows[id] ?: return false
            rows[id] = p.copy(status = status)
            return true
        }

        /** Para simular que aprobar falla a mitad de camino. */
        var failUpdateStatus: RuntimeException? = null
    }

    private class MemInvites : TeamPriorityInviteRepository() {
        val rows = mutableListOf<TeamPriorityInviteRecord>()
        private fun replace(old: TeamPriorityInviteRecord, new: TeamPriorityInviteRecord) {
            rows[rows.indexOf(old)] = new
        }
        override fun createAll(convocatoryId: UUID, playerIds: Collection<UUID>) {
            playerIds.forEach { rows += TeamPriorityInviteRecord(UUID.randomUUID(), convocatoryId, it, PriorityResponse.PENDING, null, null) }
        }
        override fun find(convocatoryId: UUID, playerId: UUID) =
            rows.firstOrNull { it.convocatoryId == convocatoryId && it.playerId == playerId }
        override fun findByConvocatory(convocatoryId: UUID) = rows.filter { it.convocatoryId == convocatoryId }
        override fun countPending(convocatoryId: UUID) =
            rows.count { it.convocatoryId == convocatoryId && it.response == PriorityResponse.PENDING }
        override fun pendingFor(playerId: UUID) =
            rows.filter { it.playerId == playerId && it.response == PriorityResponse.PENDING }
        /** Simula que la invitación venció (openDue / onMemberRemoved) justo antes de responder. */
        var expireBeforeRespond = false

        override fun respond(convocatoryId: UUID, playerId: UUID, response: String, now: LocalDateTime, postulationId: UUID?): Boolean {
            if (expireBeforeRespond) {
                find(convocatoryId, playerId)?.let { replace(it, it.copy(response = PriorityResponse.EXPIRED)) }
            }
            val i = find(convocatoryId, playerId)?.takeIf { it.response == PriorityResponse.PENDING } ?: return false
            replace(i, i.copy(response = response, respondedAt = now, postulationId = postulationId))
            return true
        }
        override fun declineByPostulation(postulationId: UUID, now: LocalDateTime): Boolean {
            val i = rows.firstOrNull { it.postulationId == postulationId && it.response == PriorityResponse.ACCEPTED } ?: return false
            replace(i, i.copy(response = PriorityResponse.DECLINED))
            return true
        }
        override fun expirePending(convocatoryId: UUID, now: LocalDateTime): Int {
            val pending = rows.filter { it.convocatoryId == convocatoryId && it.response == PriorityResponse.PENDING }
            pending.forEach { replace(it, it.copy(response = PriorityResponse.EXPIRED)) }
            return pending.size
        }
    }

    private inner class MemTeams(var activeMembers: List<UUID>) : TeamRepository() {
        override fun findById(teamId: UUID) = if (teamId == this@TeamPriorityServiceTest.teamId)
            TeamRecord(teamId, organizerId, "Org", "Los del martes", now0) else null
        override fun members(teamId: UUID) = activeMembers.map {
            TeamMemberRecord(teamId, it, "M", null, null, TeamMemberStatus.ACTIVE, now0, now0)
        }
    }

    private class Pushes : FcmService(serviceAccountPath = null) {
        val sent = mutableListOf<Pair<String?, Map<String, String>>>()
        override fun sendToToken(token: String?, title: String, body: String, data: Map<String, String>): Boolean {
            sent += token to data
            return true
        }
        fun count(type: String) = sent.count { it.second["type"] == type }
    }

    private class Users : UserRepository() {
        /** Simula que leer el token falla (BD caída) después del commit. */
        var failToken = false
        override fun findById(userId: UUID) =
            UserRecord(userId, "uid", "Jugador", null, null, null)
        override fun getFcmToken(userId: UUID): String? {
            if (failToken) throw IllegalStateException("BD caída")
            return "tok-$userId"
        }
        override fun findNearbyPlayersToNotify(lat: Double, lng: Double, radiusMeters: Double, excludeUserId: UUID) =
            listOf(NearbyPlayer(UUID.randomUUID(), "near"))
    }

    private class Pins : PinBroadcaster {
        val opened = mutableListOf<Int>()
        var closed = 0
        override fun newPin(c: ConvocatoryRecord, slots: Int, excludeUserId: String?) { opened += slots }
        override fun pinClosed(c: ConvocatoryRecord, excludeUserId: String?) { closed++ }
    }

    private val convocatories = MemConvocatories()
    private val postulations = MemPostulations(convocatories)
    private val invites = MemInvites()
    private val fcm = Pushes()
    private val users = Users()
    private val pins = Pins()
    private val teamsRepo = MemTeams(members)
    private val notifier = object : NearbyNotifier(users, fcm, 50.0) {
        var calls = 0
        override fun notify(c: ConvocatoryRecord, text: PushText, type: String) { calls++ }
    }

    init {
        convocatories.snapshot = {
            val c = HashMap(convocatories.rows)
            val p = HashMap(postulations.rows)
            val i = ArrayList(invites.rows)
            val restore: () -> Unit = {
                convocatories.rows.clear(); convocatories.rows.putAll(c)
                postulations.rows.clear(); postulations.rows.putAll(p)
                invites.rows.clear(); invites.rows.addAll(i)
            }
            restore
        }
    }

    private val priority = TeamPriorityService(
        convocatories = convocatories, invites = invites, postulations = postulations,
        teams = teamsRepo, users = users, fcm = fcm, notifier = notifier, broadcaster = pins,
        creator = PostulationCreator(postulations, convocatories, users, fcm), clock = clock,
    )
    private val convocatoryService = ConvocatoryService(
        repository = convocatories, postulations = postulations, users = users, fcm = fcm,
        nearbyRadiusKm = 50.0, lifecycle = inertMatchLifecycle(), notifier = notifier,
        broadcaster = pins, teamPriority = priority,
    )
    private val postulationService = PostulationService(
        postulations, convocatories, users, fcm, inertMatchLifecycle(), priority,
    )

    private fun create(
        teamId: UUID? = this.teamId,
        window: Int? = 60,
        scheduledAt: LocalDateTime = now0.plusHours(5),
        slots: List<PositionSlot> = listOf(PositionSlot("Delantero", 2), PositionSlot("Defensa", 1)),
        organizer: UUID = organizerId,
    ) = convocatoryService.create(
        ConvocatoryCreate(
            organizerId = organizer, lat = 6.2, lng = -75.5, addressText = null,
            positionSlots = slots, fee = 0.0, format = "Fútbol 5", ambiente = "Recocha",
            scheduledAt = scheduledAt.toString(), teamId = teamId, teamWindowMinutes = window,
        )
    )

    // ── Crear ────────────────────────────────────────────────────────────────

    @Test
    fun crear_con_equipo_queda_team_only_sin_pin_ni_aviso_a_cercanos_e_invita_solo_a_activos() {
        val c = create()

        assertEquals("team_only", c.status)
        assertEquals(now0.plusMinutes(60).toString(), c.teamWindowEndsAt)
        assertEquals(0, notifier.calls, "No debe avisar a los cercanos")
        assertTrue(pins.opened.isEmpty(), "No debe haber new_pin en la fase privada")
        assertEquals(members.toSet(), invites.findByConvocatory(c.id).map { it.playerId }.toSet())
        assertEquals(members.size, fcm.count("team_priority"))
    }

    @Test
    fun el_organizador_se_excluye_de_la_foto_de_invitaciones() {
        teamsRepo.activeMembers = members + organizerId
        val c = create()
        assertEquals(members.size, invites.findByConvocatory(c.id).size)
    }

    @Test
    fun crear_sin_equipo_sigue_siendo_publica_al_instante() {
        val c = create(teamId = null, window = null)

        assertEquals("active", c.status)
        assertEquals(1, notifier.calls)
        assertEquals(listOf(3), pins.opened)
        assertEquals(0, fcm.count("team_priority"))
    }

    @Test
    fun ventana_que_no_cierra_una_hora_antes_del_partido_es_400() {
        // Partido en 1 h 30; ventana de 60 min cierra solo 30 min antes.
        assertFailsWith<IllegalArgumentException> { create(scheduledAt = now0.plusMinutes(90), window = 60) }
        // Con 30 min sí cabe (cierra 60 min antes: justo en el límite).
        create(scheduledAt = now0.plusMinutes(90), window = 30)
    }

    @Test
    fun ventana_fuera_de_las_opciones_es_400() {
        assertFailsWith<IllegalArgumentException> { create(window = 45) }
        assertFailsWith<IllegalArgumentException> { create(window = null) }
    }

    @Test
    fun equipo_sin_miembros_activos_es_400() {
        teamsRepo.activeMembers = emptyList()
        assertFailsWith<IllegalArgumentException> { create() }
        assertTrue(convocatories.rows.isEmpty(), "No debe crearse nada")
    }

    @Test
    fun equipo_ajeno_es_403() {
        assertFailsWith<TeamForbidden> { create(organizer = UUID.randomUUID()) }
    }

    // ── Responder ────────────────────────────────────────────────────────────

    @Test
    fun voy_entra_aprobado_en_team_only() {
        val c = create()
        priority.respond(c.id, members[0], accept = true, position = "Delantero")

        val p = postulations.rows.values.single()
        assertEquals("approved", p.status)
        assertEquals(members[0], p.playerId)
        assertEquals(PriorityResponse.ACCEPTED, invites.find(c.id, members[0])?.response)
        assertEquals(p.id, invites.find(c.id, members[0])?.postulationId)
        assertEquals("team_only", convocatories.findById(c.id)?.status, "Aún faltan respuestas")
    }

    @Test
    fun voy_avisa_al_organizador_que_se_apunto_y_no_pide_revisar() {
        val c = create()
        priority.respond(c.id, members[0], accept = true, position = "Delantero")

        assertEquals(1, fcm.count("team_member_joined"))
        assertEquals(0, fcm.count("new_postulation"), "No hay nada que revisar")
        assertEquals(0, fcm.count("postulation_approved"), "El jugador ya ve que entró: sin push")
        val push = fcm.sent.single { it.second["type"] == "team_member_joined" }
        val p = postulations.rows.values.single()
        assertEquals("tok-$organizerId", push.first)
        assertEquals(
            mapOf("type" to "team_member_joined", "convocatoryId" to c.id.toString(), "postulationId" to p.id.toString()),
            push.second,
        )
    }

    @Test
    fun voy_que_llena_el_partido_avisa_partido_completo_por_push() {
        val c = create(slots = listOf(PositionSlot("Delantero", 2)))
        priority.respond(c.id, members[0], accept = true, position = "Delantero")
        assertEquals(1, fcm.count("team_member_joined"))
        assertEquals(0, fcm.count("match_filled"))

        priority.respond(c.id, members[1], accept = true, position = "Delantero")

        assertEquals(1, fcm.count("team_member_joined"))
        assertEquals(1, fcm.count("match_filled"))
        val toOrganizer = fcm.sent.filter { it.first == "tok-$organizerId" }.map { it.second["type"] }
        assertEquals(listOf("team_member_joined", "match_filled"), toOrganizer, "Nada más al organizador")
    }

    @Test
    fun voy_cancela_las_postulaciones_pendientes_que_chocan() {
        val other = create(teamId = null, window = null, organizer = UUID.randomUUID())
        val publicPending = postulationService.apply(other.id, members[0], "Delantero")
        val c = create()

        priority.respond(c.id, members[0], accept = true, position = "Delantero")

        assertEquals("cancelled", postulations.rows[publicPending.id]?.status)
        assertEquals(1, fcm.count("postulation_cancelled"))
        val push = fcm.sent.single { it.second["type"] == "postulation_cancelled" }
        assertEquals("tok-${members[0]}", push.first)
        assertEquals(other.id.toString(), push.second["convocatoryId"])
    }

    @Test
    fun voy_con_un_aprobado_a_esa_hora_es_conflicto_y_la_invitacion_sigue_pendiente() {
        val c1 = create()
        // El servicio no deja al organizador crear dos a la misma hora: la segunda
        // se arma directo en el repo, como si la hubiera creado otro dueño del equipo.
        val c2 = convocatories.create(
            ConvocatoryCreate(
                organizerId = organizerId, lat = 6.2, lng = -75.5, addressText = null,
                positionSlots = listOf(PositionSlot("Delantero", 2)), fee = 0.0, format = "Fútbol 5",
                ambiente = "Recocha", scheduledAt = c1.scheduledAt, teamId = teamId, teamWindowMinutes = 60,
                teamWindowEndsAt = now0.plusMinutes(60),
            )
        )
        priority.startPriority(c2)
        priority.respond(c1.id, members[0], accept = true, position = "Delantero")

        assertFailsWith<PostulationConflict> {
            priority.respond(c2.id, members[0], accept = true, position = "Delantero")
        }
        assertEquals(PriorityResponse.PENDING, invites.find(c2.id, members[0])?.response)
        assertTrue(postulations.rows.values.none { it.convocatoryId == c2.id })
    }

    @Test
    fun el_segundo_voy_por_el_ultimo_cupo_es_conflicto_y_su_invitacion_sigue_pendiente() {
        val c = create() // Defensa tiene 1 cupo
        priority.respond(c.id, members[0], accept = true, position = "Defensa")

        val e = assertFailsWith<PostulationConflict> {
            priority.respond(c.id, members[1], accept = true, position = "Defensa")
        }
        assertEquals("Ya no quedan cupos para esa posición", e.message)
        assertEquals(PriorityResponse.PENDING, invites.find(c.id, members[1])?.response)
        assertEquals(1, postulations.rows.values.count { it.convocatoryId == c.id }, "Un solo aprobado en el cupo")
    }

    @Test
    fun si_la_invitacion_vence_a_mitad_del_voy_no_queda_postulacion_creada() {
        val c = create()
        invites.expireBeforeRespond = true

        assertFailsWith<PostulationConflict> {
            priority.respond(c.id, members[0], accept = true, position = "Delantero")
        }
        assertTrue(postulations.rows.isEmpty(), "Se deshizo la postulación")
        assertEquals(0, fcm.count("team_member_joined") + fcm.count("new_postulation"))
    }

    @Test
    fun si_aprobar_falla_no_queda_ni_postulacion_ni_invitacion_aceptada_ni_push() {
        val c = create()
        postulations.failUpdateStatus = IllegalStateException("BD caída")

        assertFailsWith<IllegalStateException> {
            priority.respond(c.id, members[0], accept = true, position = "Delantero")
        }
        assertTrue(postulations.rows.isEmpty())
        assertEquals(PriorityResponse.PENDING, invites.find(c.id, members[0])?.response)
        assertNull(invites.find(c.id, members[0])?.postulationId)
        assertEquals(0, fcm.count("team_member_joined") + fcm.count("match_filled") + fcm.count("postulation_cancelled"))
    }

    @Test
    fun si_falla_leer_el_token_del_organizador_el_voy_queda_aprobado_y_abre_igual() {
        val c = create()
        priority.respond(c.id, members[0], false, null)
        priority.respond(c.id, members[1], false, null)
        users.failToken = true

        priority.respond(c.id, members[2], accept = true, position = "Delantero") // no lanza

        assertEquals("approved", postulations.rows.values.single().status)
        assertEquals(PriorityResponse.ACCEPTED, invites.find(c.id, members[2])?.response)
        assertEquals("active", convocatories.findById(c.id)?.status, "Era la última respuesta: maybeOpen abrió")
        assertEquals(listOf(2), pins.opened, "Y publicó con los cupos libres")
    }

    @Test
    fun la_apertura_toma_el_mismo_bloqueo_que_el_voy() {
        val c = create()
        val before = convocatories.locks
        priority.openNow(c.id, organizerId)
        assertEquals(before + 1, convocatories.locks)
    }

    @Test
    fun voy_sin_cupo_libre_en_esa_posicion_es_conflicto() {
        val c = create() // Defensa tiene 1 cupo
        priority.respond(c.id, members[0], accept = true, position = "Defensa")
        assertFailsWith<PostulationConflict> {
            priority.respond(c.id, members[1], accept = true, position = "Defensa")
        }
    }

    @Test
    fun responder_dos_veces_es_conflicto() {
        val c = create()
        priority.respond(c.id, members[0], accept = false, position = null)
        assertFailsWith<PostulationConflict> {
            priority.respond(c.id, members[0], accept = false, position = null)
        }
    }

    @Test
    fun quien_no_fue_invitado_no_puede_responder() {
        val c = create()
        assertFailsWith<PostulationForbidden> {
            priority.respond(c.id, UUID.randomUUID(), accept = false, position = null)
        }
    }

    @Test
    fun la_postulacion_publica_sigue_rechazando_team_only() {
        val c = create()
        assertFailsWith<PostulationConflict> {
            postulationService.apply(c.id, UUID.randomUUID(), "Delantero")
        }
    }

    // ── Abrir ────────────────────────────────────────────────────────────────

    @Test
    fun cuando_todos_responden_se_abre_antes_de_la_ventana_y_publica_con_los_cupos_libres() {
        val c = create() // 3 cupos
        priority.respond(c.id, members[0], true, "Delantero")
        priority.respond(c.id, members[1], false, null)
        assertEquals("team_only", convocatories.findById(c.id)?.status)
        priority.respond(c.id, members[2], false, null)

        val opened = convocatories.findById(c.id)!!
        assertEquals("active", opened.status)
        assertNotNull(opened.publishedAt)
        assertEquals(listOf(2), pins.opened, "Publica con los cupos libres: 3 − 1 aprobado del equipo")
        assertEquals(1, notifier.calls)
        assertEquals(1, fcm.count("team_window_opened"))
    }

    @Test
    fun al_vencer_la_ventana_abre_y_expira_las_pendientes() {
        val c = create()
        priority.respond(c.id, members[0], false, null)

        now = now0.plusMinutes(61)
        assertEquals(1, priority.openDue())

        assertEquals("active", convocatories.findById(c.id)?.status)
        assertEquals(PriorityResponse.DECLINED, invites.find(c.id, members[0])?.response)
        assertEquals(PriorityResponse.EXPIRED, invites.find(c.id, members[1])?.response)
        assertEquals(PriorityResponse.EXPIRED, invites.find(c.id, members[2])?.response)
    }

    @Test
    fun responder_con_la_ventana_vencida_abre_y_responde_conflicto() {
        val c = create()
        now = now0.plusMinutes(61)
        assertFailsWith<PostulationConflict> { priority.respond(c.id, members[0], false, null) }
        assertEquals("active", convocatories.findById(c.id)?.status, "Se abre aunque el scheduler se atrasó")
    }

    @Test
    fun si_el_equipo_llena_todos_los_cupos_abre_pero_no_publica() {
        val c = create(slots = listOf(PositionSlot("Delantero", 2)))
        priority.respond(c.id, members[0], true, "Delantero")
        priority.respond(c.id, members[1], true, "Delantero")
        priority.respond(c.id, members[2], false, null)

        val opened = convocatories.findById(c.id)!!
        assertEquals("active", opened.status)
        assertNull(opened.publishedAt)
        assertTrue(pins.opened.isEmpty())
        assertEquals(0, notifier.calls)
        assertEquals(1, fcm.count("match_filled"), "La celebración llegó con el Voy que llenó el partido")
        assertEquals(0, fcm.count("team_window_opened"), "No se celebra dos veces al abrir")
        assertTrue(convocatoryService.getNearby(6.2, -75.5, 1000.0).none { it.id == c.id }, "No debe salir en el mapa")
    }

    @Test
    fun si_quedan_cupos_ocupados_solo_por_pendientes_antiguos_del_equipo_si_avisa_al_abrir() {
        val c = create(slots = listOf(PositionSlot("Delantero", 2)))
        priority.respond(c.id, members[0], true, "Delantero")
        // Fila de antes del auto-aprobado: pendiente de un miembro con su invitación aceptada.
        val old = postulations.create(c.id, members[1], "Delantero")!!
        invites.respond(c.id, members[1], PriorityResponse.ACCEPTED, now, old.id)
        assertEquals("pending", postulations.rows[old.id]?.status)

        priority.respond(c.id, members[2], false, null)

        val opened = convocatories.findById(c.id)!!
        assertEquals("active", opened.status)
        assertNull(opened.publishedAt, "El pendiente del equipo ocupa el último cupo")
        assertEquals(0, fcm.count("match_filled"))
        assertEquals(1, fcm.count("team_window_opened"), "Avisa que el equipo llenó la cancha")
    }

    @Test
    fun rechazar_a_un_miembro_despues_de_abierta_publica_en_ese_momento() {
        val c = create(slots = listOf(PositionSlot("Delantero", 2)))
        priority.respond(c.id, members[0], true, "Delantero")
        priority.respond(c.id, members[1], true, "Delantero")
        priority.respond(c.id, members[2], false, null)
        assertTrue(pins.opened.isEmpty())

        val rejected = postulations.rows.values.first { it.playerId == members[0] }
        postulationService.reject(rejected.id, organizerId)

        assertEquals(listOf(1), pins.opened)
        assertEquals(1, notifier.calls)
    }

    @Test
    fun maybeOpen_y_maybePublish_son_idempotentes() {
        val c = create()
        members.forEach { priority.respond(c.id, it, false, null) }
        val pushes = fcm.count("team_window_opened")

        repeat(3) {
            assertEquals(false, priority.maybeOpen(c.id))
            assertEquals(false, priority.maybePublish(c.id))
        }
        priority.openDue()

        assertEquals(1, pins.opened.size, "2 llamadas = 1 pin")
        assertEquals(1, notifier.calls)
        assertEquals(pushes, fcm.count("team_window_opened"), "2 llamadas = 1 push")
    }

    @Test
    fun el_retiro_de_un_voy_en_team_only_cuenta_como_declined_y_puede_abrir() {
        val c = create()
        priority.respond(c.id, members[0], true, "Delantero")
        priority.respond(c.id, members[1], false, null)
        priority.respond(c.id, members[2], false, null)
        // Todos respondieron → ya abrió. Probamos el retiro en un caso aún privado:
        val c2 = create(scheduledAt = now0.plusHours(9))
        priority.respond(c2.id, members[0], true, "Delantero")
        val p = postulations.rows.values.first { it.convocatoryId == c2.id }

        postulationService.withdraw(p.id, members[0])

        assertEquals(PriorityResponse.DECLINED, invites.find(c2.id, members[0])?.response)
    }

    // ── Abrir ya / cancelar / equipo ─────────────────────────────────────────

    @Test
    fun abrir_ya_solo_el_organizador_y_solo_en_team_only() {
        val c = create()
        assertFailsWith<PostulationForbidden> { priority.openNow(c.id, UUID.randomUUID()) }

        val opened = priority.openNow(c.id, organizerId)
        assertEquals("active", opened.status)
        assertEquals(0, fcm.count("team_window_opened"), "El organizador ya ve el resultado: sin push")
        assertEquals(listOf(3), pins.opened)

        assertFailsWith<PostulationConflict> { priority.openNow(c.id, organizerId) }
    }

    @Test
    fun cancelar_en_team_only_expira_las_invitaciones_y_no_emite_pin_closed() {
        val c = create()
        convocatoryService.cancel(c.id, organizerId, "Lluvia")

        assertEquals("cancelled", convocatories.findById(c.id)?.status)
        assertTrue(invites.findByConvocatory(c.id).all { it.response == PriorityResponse.EXPIRED })
        assertEquals(0, pins.closed, "Nunca hubo pin")
    }

    @Test
    fun cancelar_una_publicada_si_emite_pin_closed() {
        val c = create()
        priority.openNow(c.id, organizerId)
        convocatoryService.cancel(c.id, organizerId, "Lluvia")
        assertEquals(1, pins.closed)
    }

    @Test
    fun borrar_el_equipo_abre_sus_team_only() {
        val c = create()
        priority.onTeamDeleted(teamId)

        val opened = convocatories.findById(c.id)!!
        assertEquals("active", opened.status)
        assertEquals(listOf(3), pins.opened)
    }

    @Test
    fun quitar_a_un_miembro_expira_su_invitacion_y_conserva_su_postulacion() {
        val c = create()
        priority.respond(c.id, members[0], true, "Delantero")
        priority.respond(c.id, members[1], false, null)

        priority.onMemberRemoved(teamId, members[2])

        assertEquals(PriorityResponse.EXPIRED, invites.find(c.id, members[2])?.response)
        assertEquals("approved", postulations.rows.values.single().status)
        assertEquals("active", convocatories.findById(c.id)?.status, "Era la última pendiente: se abre")
    }

    // ── Lecturas ─────────────────────────────────────────────────────────────

    @Test
    fun getMine_incluye_team_only_con_el_conteo_de_respuestas_y_getNearby_no_la_filtra() {
        val c = create()
        priority.respond(c.id, members[0], false, null)

        val mine = convocatoryService.getMine(organizerId).single()
        assertEquals("team_only", mine.status)
        assertEquals(1, mine.teamResponded)
        assertEquals(3, mine.teamInvited)
        assertTrue(convocatoryService.getNearby(6.2, -75.5, 1000.0).isEmpty())
    }

    @Test
    fun getById_abre_la_ventana_vencida_al_leer() {
        val c = create()
        now = now0.plusMinutes(61)
        assertEquals("active", convocatoryService.getById(c.id)?.status)
    }

    @Test
    fun pendingFor_lista_solo_lo_que_espera_mi_respuesta_con_las_posiciones_libres() {
        val c = create()
        priority.respond(c.id, members[0], true, "Defensa")

        val view = priority.pendingFor(members[1]).single()
        assertEquals(c.id, view.convocatory.id)
        assertEquals(listOf(PositionSlot("Delantero", 2)), view.freePositions, "Defensa ya tiene su cupo ocupado")
        assertTrue(priority.pendingFor(members[0]).isEmpty(), "Ya respondió")
    }

    // ── Perfil de pruebas (GameRules.TESTING) ────────────────────────────────

    private fun createTesting(window: Int?, scheduledAt: LocalDateTime = now0.plusMinutes(5)): ConvocatoryRecord {
        val testingPriority = TeamPriorityService(
            convocatories = convocatories, invites = invites, postulations = postulations,
            teams = teamsRepo, users = users, fcm = fcm, notifier = notifier, broadcaster = pins,
            creator = PostulationCreator(postulations, convocatories, users, fcm, GameRules.TESTING),
            clock = clock, rules = GameRules.TESTING,
        )
        val testingConvocatories = ConvocatoryService(
            repository = convocatories, postulations = postulations, users = users, fcm = fcm,
            nearbyRadiusKm = 50.0, lifecycle = inertMatchLifecycle(), notifier = notifier,
            broadcaster = pins, teamPriority = testingPriority, rules = GameRules.TESTING,
        )
        return testingConvocatories.create(
            ConvocatoryCreate(
                organizerId = organizerId, lat = 6.2, lng = -75.5, addressText = null,
                positionSlots = listOf(PositionSlot("Delantero", 2)), fee = 0.0, format = "Fútbol 5",
                ambiente = "Recocha", scheduledAt = scheduledAt.toString(), teamId = teamId, teamWindowMinutes = window,
            ),
        )
    }

    @Test
    fun con_el_perfil_de_pruebas_un_partido_a_mas_5_acepta_ventana_de_1_min() {
        val c = createTesting(window = 1)
        assertEquals("team_only", c.status)
        assertEquals(now0.plusMinutes(1).toString(), c.teamWindowEndsAt)
    }

    @Test
    fun con_el_perfil_de_pruebas_un_partido_a_mas_5_acepta_ventana_de_2_min() {
        assertEquals("team_only", createTesting(window = 2).status)
    }

    @Test
    fun con_el_perfil_de_pruebas_las_opciones_son_1_2_5_10_y_cierran_2_min_antes() {
        val notAnOption = assertFailsWith<IllegalArgumentException> { createTesting(window = 30) }
        assertEquals("La ventana debe ser de 1 min, 2 min, 5 min o 10 min", notAnOption.message)
        val tooLate = assertFailsWith<IllegalArgumentException> { createTesting(window = 5) }
        assertEquals("La ventana debe cerrar al menos 2 min antes del partido", tooLate.message)
    }

    @Test
    fun en_produccion_los_mensajes_de_la_ventana_son_los_de_siempre() {
        val notAnOption = assertFailsWith<IllegalArgumentException> { create(window = 45) }
        assertEquals("La ventana debe ser de 30 min, 1 h, 2 h o 6 h", notAnOption.message)
        val tooLate = assertFailsWith<IllegalArgumentException> { create(scheduledAt = now0.plusMinutes(90), window = 60) }
        assertEquals("La ventana debe cerrar al menos 1 h antes del partido", tooLate.message)
    }
}
