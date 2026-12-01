package com.eldraft.backend.service

import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QuestRulesTest {

    /** Semana del lunes 30 de noviembre de 2026. */
    private val week = LocalDate.of(2026, 11, 30)
    private val nextWeek = LocalDate.of(2026, 12, 7)

    private fun north(m: Double) = 4.65 + Math.toDegrees(m / 6_371_000.0)

    private fun match(
        at: LocalDateTime,
        scan: LocalDateTime = at,
        lat: Double = 4.65,
        score: Double? = null,
    ) = VerifiedMatch(UUID.randomUUID(), at, scan, false, "Competitivo", lat, -74.05, "Defensa", at.minusDays(1), score)

    @Test
    fun la_asignacion_es_determinista() {
        val player = UUID.randomUUID()
        val first = QuestRules.assign(player, week)
        repeat(5) { assertEquals(first, QuestRules.assign(player, week)) }
    }

    @Test
    fun uno_por_nivel_y_tres_familias_distintas() {
        val random = Random(2026)
        val seen = mutableSetOf<QuestKey>()
        val combos = mutableSetOf<List<QuestKey>>()
        repeat(500) {
            val player = UUID(random.nextLong(), random.nextLong())
            val weekStart = week.plusWeeks(random.nextLong(0, 200))
            val quests = QuestRules.assign(player, weekStart)
            assertEquals(listOf(QuestTier.EASY, QuestTier.MEDIUM, QuestTier.HARD), quests.map { it.tier })
            assertEquals(3, quests.map { it.family }.toSet().size, "familias repetidas para $player en $weekStart: $quests")
            seen += quests
            combos += quests
        }
        // En 500 asignaciones sale todo el catálogo y las 10 combinaciones válidas
        // (fácil jugar → 2 × 2; fácil llegar antes → 3 × 2): ninguna queda inalcanzable.
        assertEquals(QuestKey.entries.toSet(), seen)
        assertEquals(10, combos.size)
    }

    @Test
    fun vectores_fijos_de_crc32() {
        // Calculados aparte en Python: zlib.crc32 (mismo polinomio que
        // java.util.zip.CRC32) y fmix32 de MurmurHash3. Si cambian, la semana en
        // curso de todos los jugadores cambia de retos.
        val one = UUID.fromString("00000000-0000-0000-0000-000000000001")
        assertEquals(4177877912L, QuestRules.seed(one, week, QuestTier.EASY))
        assertEquals(2911378233L, QuestRules.seed(one, week, QuestTier.MEDIUM))
        assertEquals(1903353565L, QuestRules.seed(one, week, QuestTier.HARD))
        assertEquals(1541582759L, QuestRules.mix(4177877912L))
        assertEquals(1364076727L, QuestRules.mix(1L))
        assertEquals(listOf(QuestKey.EARLY_1, QuestKey.PLAY_2, QuestKey.FAIR_PLAY_2), QuestRules.assign(one, week))
        assertEquals(listOf(QuestKey.EARLY_1, QuestKey.FAIR_PLAY_1, QuestKey.PLAY_3), QuestRules.assign(one, nextWeek))
        val other = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
        assertEquals(listOf(QuestKey.EARLY_1, QuestKey.FAIR_PLAY_1, QuestKey.NEW_VENUE_2), QuestRules.assign(other, week))
        assertEquals(listOf(QuestKey.EARLY_1, QuestKey.PLAY_2, QuestKey.NEW_VENUE_2), QuestRules.assign(other, nextWeek))
    }

    @Test
    fun puntos_por_nivel() {
        assertEquals(listOf(5, 10, 15), QuestTier.entries.map { QuestRules.points(it) })
    }

    @Test
    fun domingo_23_59_cuenta_en_su_semana_y_lunes_00_00_en_la_siguiente() {
        val sunday = match(at = LocalDateTime.of(2026, 12, 6, 23, 30), scan = LocalDateTime.of(2026, 12, 6, 23, 59))
        val monday = match(at = LocalDateTime.of(2026, 12, 6, 23, 50), scan = LocalDateTime.of(2026, 12, 7, 0, 0))
        val history = listOf(sunday, monday)
        assertEquals(1, QuestRules.progress(QuestKey.PLAY_1, history, week))
        assertEquals(1, QuestRules.progress(QuestKey.PLAY_1, history, nextWeek))
        // La semana del reto es la del escaneo, no la de la hora de inicio.
        assertEquals(2, QuestRules.progress(QuestKey.PLAY_2, history, week) + QuestRules.progress(QuestKey.PLAY_2, history, nextWeek))
    }

    @Test
    fun cancha_nueva_es_contra_lo_jugado_antes() {
        val before = match(at = LocalDateTime.of(2026, 11, 25, 19, 0))
        val sameVenue = match(at = LocalDateTime.of(2026, 12, 1, 19, 0), lat = north(150.0))
        assertEquals(0, QuestRules.progress(QuestKey.NEW_VENUE_1, listOf(before, sameVenue), week))
        val newVenue = match(at = LocalDateTime.of(2026, 12, 2, 19, 0), lat = north(1500.0))
        assertEquals(1, QuestRules.progress(QuestKey.NEW_VENUE_1, listOf(before, sameVenue, newVenue), week))
        // Dos canchas nuevas en la misma semana completan el difícil.
        val another = match(at = LocalDateTime.of(2026, 12, 3, 19, 0), lat = north(3000.0))
        assertEquals(2, QuestRules.progress(QuestKey.NEW_VENUE_2, listOf(before, sameVenue, newVenue, another), week))
    }

    @Test
    fun llegar_antes_es_antes_de_la_hora_exacta() {
        val at = LocalDateTime.of(2026, 12, 2, 19, 0)
        assertEquals(0, QuestRules.progress(QuestKey.EARLY_1, listOf(match(at = at, scan = at)), week))
        assertEquals(1, QuestRules.progress(QuestKey.EARLY_1, listOf(match(at = at, scan = at.minusMinutes(1))), week))
    }

    @Test
    fun deportividad_desde_4_5_con_la_nota_guardada() {
        val at = LocalDateTime.of(2026, 12, 2, 19, 0)
        assertEquals(1, QuestRules.progress(QuestKey.FAIR_PLAY_1, listOf(match(at = at, score = 4.5)), week))
        assertEquals(0, QuestRules.progress(QuestKey.FAIR_PLAY_1, listOf(match(at = at, score = 4.49)), week))
        assertEquals(0, QuestRules.progress(QuestKey.FAIR_PLAY_1, listOf(match(at = at, score = null)), week))
    }

    @Test
    fun catalogo_de_9_con_un_reto_de_deportividad_por_nivel_medio_y_dificil() {
        assertEquals(9, QuestKey.entries.size)
        assertEquals(listOf(2, 3, 4), QuestTier.entries.map { t -> QuestKey.entries.count { it.tier == t } })
        assertTrue(QuestKey.entries.filter { it.family == QuestFamily.FAIR_PLAY }.all { it.family.stage == EvaluationStage.SPORTSMANSHIP })
    }
}
