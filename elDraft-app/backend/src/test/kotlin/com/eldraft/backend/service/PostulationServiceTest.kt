package com.eldraft.backend.service

import com.eldraft.backend.notifications.FcmService
import com.eldraft.backend.notifications.PushCopy
import com.eldraft.backend.repository.ConvocatoryRecord
import com.eldraft.backend.repository.ConvocatoryRepository
import com.eldraft.backend.repository.MyPostulationRecord
import com.eldraft.backend.repository.PositionSlot
import com.eldraft.backend.repository.PostulationRecord
import com.eldraft.backend.repository.PostulationRepository
import com.eldraft.backend.repository.RatingRepository
import com.eldraft.backend.repository.UserRecord
import com.eldraft.backend.repository.UserRepository
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Verifica la lógica de autorización y conflictos de PostulationService usando
 * repos falsos (sin base de datos). Las clases de repo se hicieron `open` para
 * poder sustituir solo los métodos que el servicio consulta.
 */
class PostulationServiceTest {

    private val organizerId = UUID.randomUUID()
    private val playerId = UUID.randomUUID()
    private val convocatoryId = UUID.randomUUID()
    private val postulationId = UUID.randomUUID()

    private fun convocatory(status: String = "active", organizer: UUID = organizerId) =
        ConvocatoryRecord(
            id = convocatoryId, organizerId = organizer, lat = 6.2, lng = -75.5,
            addressText = null, slotsNeeded = 3, positionRequired = "Delantero",
            positionSlots = listOf(PositionSlot("Delantero", 3)),
            fee = 0.0, format = "Fútbol 5", ambiente = "Recocha", status = status,
            scheduledAt = "2026-06-10T19:00:00",
        )

    private fun postulation(status: String = "pending") = PostulationRecord(
        id = postulationId, convocatoryId = convocatoryId, playerId = playerId,
        position = "Delantero", status = status, createdAt = "2026-06-07T10:00:00", player = null,
    )

    /** Partido de mañana: aún no ha terminado, pase lo que pase con la postulación. */
    private fun futureConvocatory(status: String = "active") =
        convocatory(status = status).copy(
            scheduledAt = java.time.LocalDateTime.now().plusDays(1).withNano(0).toString(),
        )

    private fun mine(postulationStatus: String, convocatory: ConvocatoryRecord) =
        MyPostulationRecord(id = postulationId, status = postulationStatus, convocatory = convocatory)

    private class FakeConvocatoryRepo(val record: ConvocatoryRecord?) : ConvocatoryRepository() {
        override fun findById(id: UUID): ConvocatoryRecord? = record
    }

    private class FakePostulationRepo(
        val createResult: PostulationRecord? = null,
        val byId: PostulationRecord? = null,
        val mine: List<MyPostulationRecord> = emptyList(),
    ) : PostulationRepository() {
        var lastStatus: String? = null
        // Todas las actualizaciones de estado (id -> nuevo estado), para verificar
        // tanto la decisión principal como las cancelaciones automáticas.
        val statusUpdates = mutableListOf<Pair<UUID, String>>()
        override fun create(convocatoryId: UUID, playerId: UUID, position: String): PostulationRecord? = createResult
        override fun findById(id: UUID): PostulationRecord? = byId
        override fun findByPlayer(playerId: UUID): List<MyPostulationRecord> = mine
        override fun findByConvocatory(convocatoryId: UUID): List<PostulationRecord> = emptyList()
        override fun updateStatus(id: UUID, status: String): Boolean {
            lastStatus = status
            statusUpdates += id to status
            return true
        }
    }

    /** Convocatoria mínima a una hora dada, para armar MyPostulationRecord en los fakes. */
    private fun convAt(id: UUID, schedule: String) = ConvocatoryRecord(
        id = id, organizerId = organizerId, lat = 6.2, lng = -75.5,
        addressText = null, slotsNeeded = 3, positionRequired = "Delantero",
        positionSlots = listOf(PositionSlot("Delantero", 3)),
        fee = 0.0, format = "Fútbol 5", ambiente = "Recocha", status = "active",
        scheduledAt = schedule,
    )

    private fun mine(id: UUID, status: String, schedule: String) =
        MyPostulationRecord(id = id, status = status, convocatory = convAt(id, schedule))

    /** UserRepo falso: el servicio solo consulta nombre y token FCM para el push. */
    private class FakeUserRepo : UserRepository() {
        override fun findById(userId: UUID): UserRecord? =
            UserRecord(id = userId, firebaseUid = "uid", name = "Test", email = null, phone = null, avatarUrl = null)
        override fun getFcmToken(userId: UUID): String? = null
    }

    /** FCM deshabilitado (sin service account): los envíos son no-ops. */
    private val fcmDisabled = FcmService(serviceAccountPath = null)

    /** Crea el servicio con las dependencias de notificación inertes. */
    private fun service(post: PostulationRepository, conv: ConvocatoryRepository) =
        PostulationService(post, conv, FakeUserRepo(), fcmDisabled, inertMatchLifecycle())

    @Test
    fun apply_exitoso_crea_postulacion() {
        val service = service(
            FakePostulationRepo(createResult = postulation()),
            FakeConvocatoryRepo(convocatory()),
        )
        val result = service.apply(convocatoryId, playerId, "Delantero")
        assertEquals("pending", result.status)
    }

    @Test
    fun apply_a_convocatoria_inexistente_falla() {
        val service = service(FakePostulationRepo(), FakeConvocatoryRepo(null))
        assertFailsWith<PostulationNotFound> { service.apply(convocatoryId, playerId, "Delantero") }
    }

    @Test
    fun apply_a_convocatoria_cerrada_falla() {
        val service = service(
            FakePostulationRepo(createResult = postulation()),
            FakeConvocatoryRepo(convocatory(status = "full")),
        )
        assertFailsWith<PostulationConflict> { service.apply(convocatoryId, playerId, "Delantero") }
    }

    @Test
    fun organizador_no_puede_postularse_a_su_convocatoria() {
        val service = service(
            FakePostulationRepo(createResult = postulation()),
            FakeConvocatoryRepo(convocatory()),
        )
        assertFailsWith<PostulationConflict> { service.apply(convocatoryId, organizerId, "Delantero") }
    }

    @Test
    fun postulacion_duplicada_falla() {
        // El repo devuelve null cuando ya existe.
        val service = service(
            FakePostulationRepo(createResult = null),
            FakeConvocatoryRepo(convocatory()),
        )
        assertFailsWith<PostulationConflict> { service.apply(convocatoryId, playerId, "Delantero") }
    }

    @Test
    fun solo_organizador_ve_postulantes() {
        val service = service(FakePostulationRepo(), FakeConvocatoryRepo(convocatory()))
        assertFailsWith<PostulationForbidden> { service.getApplicants(convocatoryId, playerId) }
    }

    @Test
    fun solo_organizador_aprueba() {
        val service = service(
            FakePostulationRepo(byId = postulation()),
            FakeConvocatoryRepo(convocatory()),
        )
        assertFailsWith<PostulationForbidden> { service.approve(postulationId, playerId) }
    }

    @Test
    fun organizador_aprueba_correctamente() {
        val postRepo = FakePostulationRepo(byId = postulation())
        val service = service(postRepo, FakeConvocatoryRepo(convocatory()))
        service.approve(postulationId, organizerId)
        assertEquals("approved", postRepo.lastStatus)
    }

    @Test
    fun organizador_rechaza_correctamente() {
        val postRepo = FakePostulationRepo(byId = postulation())
        val service = service(postRepo, FakeConvocatoryRepo(convocatory()))
        service.reject(postulationId, organizerId)
        assertEquals("rejected", postRepo.lastStatus)
    }

    // --- Conflicto de horario (duración asumida de 60 min) ---

    @Test
    fun no_puede_postularse_si_ya_tiene_un_aprobado_solapado() {
        // Ya aprobado a las 19:00; la nueva convocatoria es a las 19:00 (choca).
        val postRepo = FakePostulationRepo(
            createResult = postulation(),
            mine = listOf(mine(UUID.randomUUID(), "approved", "2026-06-10T19:00:00")),
        )
        val service = service(postRepo, FakeConvocatoryRepo(convocatory()))
        assertFailsWith<PostulationConflict> { service.apply(convocatoryId, playerId, "Delantero") }
    }

    @Test
    fun puede_postularse_si_el_aprobado_no_solapa() {
        // Aprobado a las 17:30 (termina 18:30); la nueva es a las 19:00 → no choca.
        val postRepo = FakePostulationRepo(
            createResult = postulation(),
            mine = listOf(mine(UUID.randomUUID(), "approved", "2026-06-10T17:30:00")),
        )
        val service = service(postRepo, FakeConvocatoryRepo(convocatory()))
        assertEquals("pending", service.apply(convocatoryId, playerId, "Delantero").status)
    }

    @Test
    fun una_pendiente_solapada_no_bloquea_postularse() {
        // Solo las APROBADAS bloquean; una pendiente a la misma hora sí se permite.
        val postRepo = FakePostulationRepo(
            createResult = postulation(),
            mine = listOf(mine(UUID.randomUUID(), "pending", "2026-06-10T19:00:00")),
        )
        val service = service(postRepo, FakeConvocatoryRepo(convocatory()))
        assertEquals("pending", service.apply(convocatoryId, playerId, "Delantero").status)
    }

    @Test
    fun al_aprobar_se_cancelan_las_pendientes_solapadas() {
        val clashId = UUID.randomUUID()   // pendiente que choca con el aprobado (19:00)
        val farId = UUID.randomUUID()     // pendiente que NO choca (21:00)
        val postRepo = FakePostulationRepo(
            byId = postulation(),         // la que se aprueba, convocatoria a las 19:00
            mine = listOf(
                mine(clashId, "pending", "2026-06-10T19:30:00"),
                mine(farId, "pending", "2026-06-10T21:00:00"),
            ),
        )
        val service = service(postRepo, FakeConvocatoryRepo(convocatory()))
        service.approve(postulationId, organizerId)

        // El aprobado quedó approved y la pendiente solapada quedó cancelled.
        assertTrue(postRepo.statusUpdates.contains(postulationId to "approved"))
        assertTrue(postRepo.statusUpdates.contains(clashId to "cancelled"))
        // La pendiente lejana NO se tocó.
        assertTrue(postRepo.statusUpdates.none { it.first == farId })
    }

    @Test
    fun mis_postulaciones_ocultan_el_partido_cancelado_aunque_sea_futuro() {
        // El organizador canceló: la postulación queda 'cancelled' y no lleva a
        // ningún sitio, así que no debe seguir entre los próximos.
        val repo = FakePostulationRepo(
            mine = listOf(mine("cancelled", futureConvocatory(status = "cancelled"))),
        )
        val result = service(repo, FakeConvocatoryRepo(null)).getMyPostulations(playerId)
        assertTrue(result.isEmpty(), "Una postulación cancelada no debe aparecer")
    }

    @Test
    fun mis_postulaciones_conservan_las_vigentes_de_partidos_futuros() {
        val repo = FakePostulationRepo(mine = listOf(mine("approved", futureConvocatory())))
        val result = service(repo, FakeConvocatoryRepo(null)).getMyPostulations(playerId)
        assertEquals(1, result.size, "Un partido futuro vigente debe seguir listado")
    }

    @Test
    fun mis_postulaciones_vienen_decoradas_con_attendanceRecord_y_canRate() {
        // La lista del jugador debe traer el estado de asistencia del partido y si
        // puede calificar, para que la app decida qué botones mostrar.
        val canRateLifecycle = MatchLifecycle(
            ratings = object : RatingRepository() {
                override fun attended(convocatoryId: UUID, userId: UUID) = false
                override fun canRate(convocatoryId: UUID, userId: UUID) = true
                override fun hasAnyScan(convocatoryId: UUID) = false
            },
            declarations = inertDeclarations(),
            noShow = inertNoShow(),
        )
        val repo = FakePostulationRepo(mine = listOf(mine("approved", futureConvocatory())))
        val service = PostulationService(repo, FakeConvocatoryRepo(null), FakeUserRepo(), fcmDisabled, canRateLifecycle)

        val item = service.getMyPostulations(playerId).single()

        assertEquals("pending", item.attendanceRecord, "Sin registro de asistencia la lista debe decir pending")
        assertTrue(item.canRate, "Si el lifecycle permite calificar, la lista debe marcarlo")
    }

    // --- Aprobar: cupos que quedan y "¡partido completo!" ---

    /** Repo con estado: las postulaciones de la convocatoria cambian al decidir. */
    private class StatefulPostulationRepo(initial: List<PostulationRecord>) : PostulationRepository() {
        val byId = initial.associateBy { it.id }.toMutableMap()
        override fun findById(id: UUID): PostulationRecord? = byId[id]
        override fun findByConvocatory(convocatoryId: UUID): List<PostulationRecord> =
            byId.values.filter { it.convocatoryId == convocatoryId }
        override fun findByPlayer(playerId: UUID): List<MyPostulationRecord> = emptyList()
        override fun updateStatus(id: UUID, status: String): Boolean {
            val p = byId[id] ?: return false
            byId[id] = p.copy(status = status)
            return true
        }
    }

    /** Hooks inertes salvo quiénes son del equipo priorizado. */
    private class TeamHooks(val team: Set<UUID>) : TeamPriorityHooks by NoTeamPriorityHooks {
        override fun teamPlayers(convocatoryId: UUID): Set<UUID> = team
    }

    private fun post(status: String, player: UUID = UUID.randomUUID(), position: String = "Delantero") =
        PostulationRecord(
            id = UUID.randomUUID(), convocatoryId = convocatoryId, playerId = player,
            position = position, status = status, createdAt = "2026-06-07T10:00:00", player = null,
        )

    /** Convocatoria de 3 delanteros (ver [convocatory]). */
    private fun approvalService(repo: PostulationRepository, team: Set<UUID> = emptySet()) =
        PostulationService(
            repo, FakeConvocatoryRepo(convocatory()), FakeUserRepo(), fcmDisabled,
            inertMatchLifecycle(), TeamHooks(team),
        )

    @Test
    fun aprobar_el_ultimo_cupo_llena_el_partido() {
        val last = post("pending")
        val repo = StatefulPostulationRepo(listOf(post("approved"), post("approved"), last))
        val result = approvalService(repo).approve(last.id, organizerId)
        assertEquals("approved", result.record.status)
        assertEquals(0, result.slotsLeft)
        assertTrue(result.filledMatch)
    }

    @Test
    fun aprobar_sin_ser_el_ultimo_cupo_no_llena() {
        val target = post("pending")
        val repo = StatefulPostulationRepo(listOf(post("approved"), target))
        val result = approvalService(repo).approve(target.id, organizerId)
        assertEquals(1, result.slotsLeft)
        assertFalse(result.filledMatch)
    }

    @Test
    fun cupo_restante_ocupado_por_pendiente_del_equipo_no_llena_hasta_aprobarlo() {
        val teamMate = UUID.randomUUID()
        val teamPending = post("pending", player = teamMate)
        val target = post("pending")
        val repo = StatefulPostulationRepo(listOf(post("approved"), target, teamPending))
        val service = approvalService(repo, team = setOf(teamMate))

        // El pendiente del equipo ocupa el último cupo: no quedan libres, pero
        // contando solo aprobados el partido todavía no está completo.
        val first = service.approve(target.id, organizerId)
        assertEquals(0, first.slotsLeft)
        assertFalse(first.filledMatch)

        // Aprobar a ese miembro es lo que llena el partido.
        val second = service.approve(teamPending.id, organizerId)
        assertEquals(0, second.slotsLeft)
        assertTrue(second.filledMatch)
    }

    @Test
    fun reaprobar_una_ya_aprobada_no_vuelve_a_celebrar() {
        val already = post("approved")
        val repo = StatefulPostulationRepo(listOf(post("approved"), post("approved"), already))
        val result = approvalService(repo).approve(already.id, organizerId)
        assertEquals(0, result.slotsLeft)
        assertFalse(result.filledMatch)
    }

    @Test
    fun aprobar_de_mas_en_un_partido_ya_completo_no_vuelve_a_celebrar() {
        val extra = post("pending")
        val repo = StatefulPostulationRepo(listOf(post("approved"), post("approved"), post("approved"), extra))
        val result = approvalService(repo).approve(extra.id, organizerId)
        assertEquals("approved", result.record.status)
        assertEquals(0, result.slotsLeft)
        assertFalse(result.filledMatch)
    }

    @Test
    fun aprobar_sin_cupos_definidos_no_celebra() {
        // position_slots vacío (o que no parseó): la suma de libres es 0 antes y
        // después, así que no hay un cupo que se haya cerrado.
        val target = post("pending")
        val repo = StatefulPostulationRepo(listOf(target))
        val service = PostulationService(
            repo, FakeConvocatoryRepo(convocatory().copy(positionSlots = emptyList())), FakeUserRepo(),
            fcmDisabled, inertMatchLifecycle(), TeamHooks(emptySet()),
        )
        val result = service.approve(target.id, organizerId)
        assertEquals(0, result.slotsLeft)
        assertFalse(result.filledMatch)
    }

    @Test
    fun aprobar_sin_ser_organizador_no_calcula_nada() {
        val target = post("pending")
        val repo = StatefulPostulationRepo(listOf(target))
        assertFailsWith<PostulationForbidden> { approvalService(repo).approve(target.id, playerId) }
        assertEquals("pending", repo.byId[target.id]?.status)
    }

    // --- perfil de pruebas (GameRules.TESTING) ---

    private class PenaltyUserRepo : UserRepository() {
        var penalties = 0
        override fun incrementCancelPenalty(userId: UUID) { penalties++ }
        override fun findById(userId: UUID): UserRecord? =
            UserRecord(id = userId, firebaseUid = "uid", name = "Test", email = null, phone = null, avatarUrl = null)
        override fun getFcmToken(userId: UUID): String? = null
    }

    /** Penalizaciones al retirarse, aprobado, de un partido que empieza en [secondsAhead] segundos. */
    private fun penaltiesWithdrawing(secondsAhead: Long, rules: GameRules): Int {
        val users = PenaltyUserRepo()
        val conv = convocatory().copy(
            scheduledAt = java.time.LocalDateTime.now().plusSeconds(secondsAhead).withNano(0).toString(),
        )
        PostulationService(
            FakePostulationRepo(byId = postulation(status = "approved")), FakeConvocatoryRepo(conv),
            users, fcmDisabled, inertMatchLifecycle(), rules = rules,
        ).withdraw(postulationId, playerId)
        return users.penalties
    }

    @Test
    fun con_el_perfil_de_pruebas_retirarse_con_menos_de_2_min_penaliza_y_con_2_no() {
        // Minutos enteros por delante: 100 s → 1 (< 2, penaliza); 130 s → 2 (no).
        assertEquals(1, penaltiesWithdrawing(100, GameRules.TESTING))
        assertEquals(0, penaltiesWithdrawing(130, GameRules.TESTING))
        // En producción, a 2 min sí penaliza (< 60).
        assertEquals(1, penaltiesWithdrawing(130, GameRules.PRODUCTION))
    }

    // --- tarjetas (capa 3c): amarilla por retiro tardío ---

    /** Avisos de amarilla al retirarse de un partido que empieza en [secondsAhead] segundos (producción). */
    private fun lateWithdrawsWhen(
        secondsAhead: Long,
        status: String = "approved",
        lifecycle: MatchLifecycle = inertMatchLifecycle(),
    ): List<Pair<UUID, UUID>> {
        val cards = RecordingCardHooks()
        val conv = convocatory().copy(
            scheduledAt = java.time.LocalDateTime.now().plusSeconds(secondsAhead).withNano(0).toString(),
        )
        PostulationService(
            FakePostulationRepo(byId = postulation(status = status)), FakeConvocatoryRepo(conv),
            PenaltyUserRepo(), fcmDisabled, lifecycle, cards = cards,
        ).withdraw(postulationId, playerId)
        return cards.lateWithdraws
    }

    @Test
    fun aprobado_que_se_retira_a_59_min_avisa_una_amarilla() {
        // 59 min y 30 s por delante → 59 minutos enteros (< 60).
        assertEquals(listOf(playerId to convocatoryId), lateWithdrawsWhen(59 * 60 + 30))
    }

    @Test
    fun aprobado_que_se_retira_a_60_min_no_avisa_amarilla() {
        assertEquals(emptyList(), lateWithdrawsWhen(60 * 60 + 30))
    }

    @Test
    fun pendiente_que_se_retira_tarde_no_avisa_amarilla() {
        assertEquals(emptyList(), lateWithdrawsWhen(5 * 60, status = "pending"))
    }

    @Test
    fun quien_ya_escaneo_no_puede_retirarse_ni_recibe_amarilla() {
        val cards = RecordingCardHooks()
        val scanned = MatchLifecycle(
            ratings = object : RatingRepository() {
                override fun attended(convocatoryId: UUID, userId: UUID) = true
                override fun canRate(convocatoryId: UUID, userId: UUID) = true
                override fun hasAnyScan(convocatoryId: UUID) = true
            },
            declarations = inertDeclarations(),
            noShow = inertNoShow(),
        )
        val conv = convocatory().copy(
            scheduledAt = java.time.LocalDateTime.now().plusMinutes(5).withNano(0).toString(),
        )
        assertFailsWith<PostulationWithdrawForbidden> {
            PostulationService(
                FakePostulationRepo(byId = postulation(status = "approved")), FakeConvocatoryRepo(conv),
                PenaltyUserRepo(), fcmDisabled, scanned, cards = cards,
            ).withdraw(postulationId, playerId)
        }
        assertEquals(emptyList(), cards.lateWithdraws)
    }

    // --- push al organizador cuando se libera una postulación ---

    private class SentPush(val title: String, val body: String, val data: Map<String, String>)

    /** FCM que no envía nada y captura cada intento. */
    private class CapturingFcm : FcmService(serviceAccountPath = null) {
        val sent = mutableListOf<SentPush>()
        override fun sendToToken(token: String?, title: String, body: String, data: Map<String, String>): Boolean {
            sent += SentPush(title, body, data)
            return true
        }
        fun released() = sent.filter { it.data["type"] == "postulation_withdrawn" }
    }

    private fun withdrawing(status: String, others: List<PostulationRecord>, fcm: CapturingFcm) {
        val me = postulation(status = status)
        PostulationService(
            StatefulPostulationRepo(listOf(me) + others), FakeConvocatoryRepo(futureConvocatory()),
            FakeUserRepo(), fcm, inertMatchLifecycle(),
        ).withdraw(postulationId, playerId)
    }

    @Test
    fun retirar_un_aprobado_avisa_al_organizador_con_los_cupos_ya_liberados() {
        val fcm = CapturingFcm()
        // 3 cupos: 2 aprobados más + el que se retira → tras liberar queda 1.
        withdrawing("approved", listOf(post("approved"), post("approved")), fcm)

        val push = fcm.released().single()
        assertEquals("Uno se bajó del bus", push.title)
        assertTrue("Se reabrió un cupo, queda 1." in push.body, push.body)
        assertEquals(
            mapOf(
                "type" to "postulation_withdrawn",
                "convocatoryId" to convocatoryId.toString(),
                "postulationId" to postulationId.toString(),
            ),
            push.data,
        )
    }

    @Test
    fun retirar_un_aprobado_con_varios_cupos_libres_usa_el_plural() {
        val fcm = CapturingFcm()
        withdrawing("approved", emptyList(), fcm)
        assertTrue("quedan 3." in fcm.released().single().body)
    }

    @Test
    fun retirar_un_pendiente_avisa_sin_hablar_de_cupos() {
        val fcm = CapturingFcm()
        withdrawing("pending", listOf(post("approved")), fcm)

        val push = fcm.released().single()
        assertFalse("cupo" in push.body.lowercase(), push.body)
        assertEquals(PushCopy.postulationWithdrawnPending("Test", "Fútbol 5").body, push.body)
    }

    @Test
    fun aprobar_en_un_partido_cancela_la_pendiente_solapada_y_avisa_a_su_organizador_sin_cupos() {
        val clashId = UUID.randomUUID()
        val fcm = CapturingFcm()
        val postRepo = FakePostulationRepo(
            byId = postulation(),
            mine = listOf(mine(clashId, "pending", "2026-06-10T19:30:00")),
        )
        PostulationService(
            postRepo, FakeConvocatoryRepo(convocatory()), FakeUserRepo(), fcm, inertMatchLifecycle(),
        ).approve(postulationId, organizerId)

        val push = fcm.released().single()
        assertEquals("Se le cruzó el horario", push.title)
        assertFalse("cupo" in push.body.lowercase(), push.body)
        assertTrue("lo aceptaron en otro" in push.body, push.body)
        assertEquals(clashId.toString(), push.data["convocatoryId"])
    }

    @Test
    fun un_fallo_al_avisar_al_organizador_no_rompe_el_retiro() {
        val fcm = object : FcmService(serviceAccountPath = null) {
            override fun sendToToken(token: String?, title: String, body: String, data: Map<String, String>): Boolean =
                error("FCM caído")
        }
        val repo = StatefulPostulationRepo(listOf(postulation(status = "pending")))
        PostulationService(
            repo, FakeConvocatoryRepo(futureConvocatory()), FakeUserRepo(), fcm, inertMatchLifecycle(),
        ).withdraw(postulationId, playerId)
        assertEquals("cancelled", repo.byId[postulationId]?.status)
    }
}
