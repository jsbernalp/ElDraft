package com.eldraft.backend.service

import com.eldraft.backend.attendance.QrTokenService
import com.eldraft.backend.repository.AttendanceRepository
import com.eldraft.backend.repository.ConvocatoryRecord
import com.eldraft.backend.repository.ConvocatoryRepository
import com.eldraft.backend.repository.DevToolsRepository
import com.eldraft.backend.repository.PositionSlot
import com.eldraft.backend.repository.QuestAssignment
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DevToolsServiceTest {

    /** Martes 1 de diciembre de 2026, 10:00: la semana en curso empieza el lunes 30. */
    private val now = LocalDateTime.of(2026, 12, 1, 10, 0)
    private val week = LocalDate.of(2026, 11, 30)
    private val me = UUID.randomUUID()
    private val other = UUID.randomUUID()

    private val points = FakePointsRepo(since = LocalDateTime.of(2026, 11, 30, 8, 0))
    private val badgeRepo = FakeBadgeRepo(points)
    private val questRepo = FakeQuestRepo(points)

    /** "Pasar semana" y reemplazo de retos en memoria, sobre [questRepo]. */
    private inner class FakeDevRepo(private val users: Set<UUID> = setOf(me)) : DevToolsRepository() {
        val shifted = mutableListOf<Int>()
        override fun shiftWeeks(weeks: Int): Int {
            shifted += weeks
            return 7
        }
        override fun userExists(userId: UUID) = userId in users
        override fun replaceQuests(playerId: UUID, weekStart: LocalDate, quests: List<QuestAssignment>, now: LocalDateTime) {
            questRepo.rows.removeAll(questRepo.of(playerId, weekStart))
            questRepo.ensureAssigned(playerId, weekStart, quests, now)
        }
    }

    private val convocatoryId = UUID.randomUUID()

    private class OneMatch(private val record: ConvocatoryRecord) : ConvocatoryRepository() {
        override fun findById(id: UUID) = record
    }

    private class Participants(private val who: Set<UUID>) : AttendanceRepository() {
        var recorded = 0
        override fun canAttend(convocatoryId: UUID, userId: UUID) = userId in who
        override fun hasAttendance(convocatoryId: UUID, playerId: UUID) = false
        override fun recordAttendance(convocatoryId: UUID, playerId: UUID, qrCode: String, expiresAt: LocalDateTime, scannedAt: LocalDateTime) {
            recorded++
        }
        override fun recomputeAttendancePct(playerId: UUID) = Unit
    }

    private val participants = Participants(setOf(me))
    private val cycleLog = mutableListOf<String>()
    private val devRepo = FakeDevRepo()

    private fun service(
        repo: DevToolsRepository = devRepo,
        random: Random = Random(7),
        rules: GameRules = GameRules.TESTING,
    ): DevToolsService {
        val clock = clockAt(now)
        val match = ConvocatoryRecord(
            id = convocatoryId, organizerId = UUID.randomUUID(), lat = 6.2, lng = -75.5,
            addressText = null, slotsNeeded = 1, positionRequired = "Arquero",
            positionSlots = listOf(PositionSlot("Arquero", 1)),
            fee = 0.0, format = "Fútbol 5", ambiente = "Recocha", status = "active",
            scheduledAt = now.plusMinutes(1).toString(),
        )
        return DevToolsService(
            cycle = GamificationCycle(GamificationStep.entries.associateWith { step -> { cycleLog += step.key; 0 } }),
            repo = repo,
            quests = QuestService(questRepo, badgeRepo, points, clock),
            attendance = AttendanceService(
                OneMatch(match), participants, QrTokenService("test-secret-1234567890"), clock, GameRules.TESTING,
            ),
            rules = rules,
            clock = clock,
            random = random,
        )
    }

    @Test
    fun con_reglas_de_produccion_ninguna_herramienta_toca_nada() = runBlocking {
        val prod = service(rules = GameRules.PRODUCTION)
        assertFailsWith<IllegalStateException> { prod.runCycle() }
        assertFailsWith<IllegalStateException> { prod.advanceWeeks(1) }
        assertFailsWith<IllegalStateException> { prod.replaceQuests(me, null, null) }
        assertFailsWith<IllegalStateException> { prod.registerArrival(me, convocatoryId, null) }
        assertTrue(devRepo.shifted.isEmpty())
        assertTrue(cycleLog.isEmpty())
    }

    // --- Pasar semana ---

    @Test
    fun pasar_0_o_9_semanas_es_400_y_no_toca_nada() = runBlocking {
        assertFailsWith<IllegalArgumentException> { service().advanceWeeks(0) }
        assertFailsWith<IllegalArgumentException> { service().advanceWeeks(9) }
        assertTrue(devRepo.shifted.isEmpty())
        assertTrue(cycleLog.isEmpty())
    }

    @Test
    fun pasar_semana_mueve_los_datos_y_luego_corre_el_ciclo() = runBlocking {
        val result = service().advanceWeeks(2)
        assertEquals(listOf(2), devRepo.shifted)
        assertEquals(2, result.weeks)
        assertEquals(7, result.shiftedRows)
        assertEquals(week, result.currentWeekStart)
        assertEquals(GamificationStep.entries.map { it.key }, cycleLog)
        assertTrue(result.cycle.failures.isEmpty())
    }

    // --- Retos ---

    @Test
    fun retos_con_dos_del_mismo_nivel_misma_familia_o_desconocidos_son_400() {
        val svc = service()
        // Dos fáciles.
        assertFailsWith<IllegalArgumentException> { svc.replaceQuests(me, null, listOf("play_1", "early_1", "play_3")) }
        // Uno por nivel pero dos de la familia "jugar".
        assertFailsWith<IllegalArgumentException> { svc.replaceQuests(me, null, listOf("play_1", "play_2", "early_2")) }
        // Clave desconocida.
        assertFailsWith<IllegalArgumentException> { svc.replaceQuests(me, null, listOf("early_1", "fair_play_1", "volar_3")) }
        // Solo dos.
        assertFailsWith<IllegalArgumentException> { svc.replaceQuests(me, null, listOf("early_1", "fair_play_1")) }
        assertTrue(questRepo.rows.isEmpty())
    }

    @Test
    fun retos_a_la_carta_reemplazan_los_3_de_la_semana_en_orden_de_nivel() {
        val svc = service()
        val result = svc.replaceQuests(me, null, listOf("new_venue_2", "early_1", "fair_play_1"))
        assertEquals(me, result.playerId)
        assertEquals(week, result.weekStart)
        assertEquals(listOf("early_1", "fair_play_1", "new_venue_2"), result.quests.map { it.key })
        assertEquals(listOf(QuestTier.EASY, QuestTier.MEDIUM, QuestTier.HARD), result.quests.map { it.tier })
        assertEquals(3, questRepo.of(me, week).size)

        // Reemplazar otra vez deja solo los nuevos.
        svc.replaceQuests(me, null, listOf("play_1", "new_venue_1", "early_2"))
        assertEquals(setOf("play_1", "new_venue_1", "early_2"), questRepo.of(me, week).map { it.questKey }.toSet())
    }

    @Test
    fun sin_claves_sortea_un_juego_valido_distinto_del_actual() {
        val current = QuestRules.assign(me, week)
        val result = service().replaceQuests(me, null, null)
        val drawn = result.quests.map { QuestKey.fromKey(it.key)!! }
        assertTrue(QuestRules.validSet(drawn))
        assertNotEquals(current.toSet(), drawn.toSet())
    }

    @Test
    fun el_sorteo_cumple_validSet_y_difiere_del_actual_en_500_semillas() {
        val current = QuestRules.assign(me, week)
        repeat(500) { seed ->
            val drawn = QuestRules.randomValidSet(current, Random(seed))
            assertTrue(QuestRules.validSet(drawn), "semilla $seed: $drawn")
            assertNotEquals(current.toSet(), drawn.toSet(), "semilla $seed")
        }
    }

    @Test
    fun todos_los_juegos_que_asigna_el_catalogo_son_validos_para_validSet() {
        val all = QuestRules.allValidSets()
        assertTrue(all.isNotEmpty())
        repeat(200) { i ->
            val assigned = QuestRules.assign(UUID.randomUUID(), week.plusWeeks(i.toLong()))
            assertTrue(QuestRules.validSet(assigned))
            assertTrue(assigned in all)
        }
    }

    @Test
    fun retos_de_otro_jugador_que_no_existe_son_400() {
        assertFailsWith<IllegalArgumentException> { service().replaceQuests(me, other, listOf("play_1", "new_venue_1", "early_2")) }
        // Si existe, se le cambian a él.
        val result = service(repo = FakeDevRepo(users = setOf(me, other))).replaceQuests(me, other, listOf("play_1", "new_venue_1", "early_2"))
        assertEquals(other, result.playerId)
        assertEquals(3, questRepo.of(other, week).size)
        assertTrue(questRepo.of(me, week).isEmpty())
    }

    // --- Llegada sin QR ---

    @Test
    fun la_llegada_de_pruebas_de_un_no_participante_es_forbidden() {
        assertFailsWith<AttendanceForbidden> { service().registerArrival(me, convocatoryId, other) }
        assertEquals(0, participants.recorded)
    }

    @Test
    fun la_llegada_de_pruebas_registra_por_defecto_a_quien_llama() {
        val result = service().registerArrival(me, convocatoryId, null)
        assertEquals(me.toString(), result.playerId)
        assertEquals(1, participants.recorded)
    }
}
