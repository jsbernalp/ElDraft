package com.eldraft.backend.service

import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BadgeRulesTest {

    private val start = LocalDateTime.of(2026, 12, 2, 19, 0)

    /** Un punto [m] metros al norte de la base: sobre un meridiano, haversine da justo [m]. */
    private fun north(m: Double) = BASE_LAT + Math.toDegrees(m / 6_371_000.0)

    /** Partido verificado; por defecto: jugador, Competitivo, a la hora, cancha base, sin nota. */
    private fun match(
        at: LocalDateTime = start,
        scan: LocalDateTime = at,
        organizer: Boolean = false,
        ambiente: String = "Competitivo",
        lat: Double = BASE_LAT,
        lng: Double = BASE_LNG,
        position: String? = if (organizer) null else "Defensa",
        postulatedAt: LocalDateTime? = if (organizer) null else at.minusDays(1),
        score: Double? = null,
    ) = VerifiedMatch(UUID.randomUUID(), at, scan, organizer, ambiente, lat, lng, position, postulatedAt, score)

    /** [n] partidos en días distintos (para no tropezar con nada del orden). */
    private fun many(n: Int, build: (LocalDateTime) -> VerifiedMatch) = List(n) { build(start.plusDays(it.toLong())) }

    @Test
    fun debut_con_el_primer_partido_verificado() {
        assertEquals(0, BadgeRules.progress(BadgeKey.DEBUT, emptyList()))
        assertFalse(BadgeKey.DEBUT in BadgeRules.earned(emptyList()))
        val first = match()
        assertEquals(setOf(BadgeKey.DEBUT), BadgeRules.unlockedBy(emptyList(), first))
        assertTrue(BadgeKey.DEBUT in BadgeRules.earned(listOf(first)))
    }

    @Test
    fun salvavidas_a_59_min_si_y_a_60_no() {
        assertTrue(BadgeRules.isLastMinute(match(postulatedAt = start.minusMinutes(59))))
        assertTrue(BadgeRules.isLastMinute(match(postulatedAt = start.minusMinutes(59).minusSeconds(59))))
        assertFalse(BadgeRules.isLastMinute(match(postulatedAt = start.minusMinutes(60))))
        assertFalse(BadgeRules.isLastMinute(match(postulatedAt = start.minusHours(5))))
        assertEquals(1, BadgeRules.progress(BadgeKey.SALVAVIDAS, listOf(match(postulatedAt = start.minusMinutes(10)))))
    }

    @Test
    fun salvavidas_vale_si_se_postulo_despues_de_empezar_y_el_organizador_no_puede() {
        assertTrue(BadgeRules.isLastMinute(match(postulatedAt = start.plusMinutes(5))))
        // El organizador no se postula: aunque le llegara una fecha, no cuenta.
        assertFalse(BadgeRules.isLastMinute(match(organizer = true, postulatedAt = start.minusMinutes(5))))
        assertFalse(BadgeRules.isLastMinute(match(postulatedAt = null)))
    }

    @Test
    fun trotamundos_a_299_m_es_la_misma_cancha_y_a_301_otra() {
        val base = match()
        val near = match(at = start.plusDays(1), lat = north(299.0))
        val far = match(at = start.plusDays(1), lat = north(301.0))
        assertEquals(1, BadgeRules.progress(BadgeKey.TROTAMUNDOS, listOf(base, near)))
        assertEquals(2, BadgeRules.progress(BadgeKey.TROTAMUNDOS, listOf(base, far)))
    }

    @Test
    fun trotamundos_pasa_de_4_a_5_con_la_quinta_cancha() {
        val four = List(4) { match(at = start.plusDays(it.toLong()), lat = north(1000.0 * it)) }
        assertEquals(4, BadgeRules.progress(BadgeKey.TROTAMUNDOS, four))
        assertFalse(BadgeKey.TROTAMUNDOS in BadgeRules.earned(four))
        // Repetir una cancha no suma.
        val repeat = match(at = start.plusDays(10), lat = north(1000.0 * 2 + 100))
        assertEquals(4, BadgeRules.progress(BadgeKey.TROTAMUNDOS, four + repeat))
        val fifth = match(at = start.plusDays(11), lat = north(4000.0))
        assertTrue(BadgeKey.TROTAMUNDOS in BadgeRules.unlockedBy(four + repeat, fifth))
    }

    @Test
    fun trotamundos_compara_contra_las_canchas_ya_contadas_en_orden() {
        // B queda a 250 m de A (misma cancha, no se cuenta); C está a 250 m de B
        // pero a 500 m de A, la única contada: C es cancha nueva.
        val a = match(at = start, lat = north(0.0))
        val b = match(at = start.plusDays(1), lat = north(250.0))
        val c = match(at = start.plusDays(2), lat = north(500.0))
        // El orden de la lista no importa: se recorren por hora de inicio.
        assertEquals(listOf(a, c), Venues.newVenues(listOf(c, b, a)))
    }

    @Test
    fun recochero_con_10_recochas_y_competitivo_no_suma() {
        val nine = many(9) { match(at = it, ambiente = "Recocha") }
        assertEquals(9, BadgeRules.progress(BadgeKey.RECOCHERO, nine))
        assertFalse(BadgeKey.RECOCHERO in BadgeRules.unlockedBy(nine, match(at = start.plusDays(20), ambiente = "Competitivo")))
        // Sin distinguir mayúsculas.
        assertTrue(BadgeKey.RECOCHERO in BadgeRules.unlockedBy(nine, match(at = start.plusDays(20), ambiente = "RECOCHA")))
    }

    @Test
    fun puntual_a_la_hora_exacta_no_suma_y_el_organizador_si() {
        assertFalse(BadgeRules.isEarly(match(scan = start)))
        assertTrue(BadgeRules.isEarly(match(scan = start.minusSeconds(1))))
        assertTrue(BadgeRules.isEarly(match(organizer = true, scan = start.minusMinutes(20))))
        val four = many(4) { match(at = it, scan = it.minusMinutes(5)) }
        assertTrue(BadgeKey.PUNTUAL in BadgeRules.unlockedBy(four, match(at = start.plusDays(9), scan = start.plusDays(9).minusMinutes(1))))
        assertFalse(BadgeKey.PUNTUAL in BadgeRules.unlockedBy(four, match(at = start.plusDays(9), scan = start.plusDays(9))))
    }

    @Test
    fun muro_solo_de_arquero_y_nunca_el_organizador() {
        val nine = many(9) { match(at = it, position = "Arquero") }
        assertFalse(BadgeKey.MURO in BadgeRules.unlockedBy(nine, match(at = start.plusDays(20), position = "Defensa")))
        assertFalse(BadgeKey.MURO in BadgeRules.unlockedBy(nine, match(at = start.plusDays(20), organizer = true, position = "Arquero")))
        assertTrue(BadgeKey.MURO in BadgeRules.unlockedBy(nine, match(at = start.plusDays(20), position = "arquero")))
    }

    @Test
    fun organizador_de_hierro_solo_cuenta_lo_organizado() {
        val organized = many(9) { match(at = it, organizer = true) }
        val played = many(5) { match(at = it.plusMonths(1)) }
        assertEquals(9, BadgeRules.progress(BadgeKey.ORGANIZADOR_DE_HIERRO, organized + played))
        assertFalse(BadgeKey.ORGANIZADOR_DE_HIERRO in BadgeRules.earned(organized + played))
        assertTrue(BadgeKey.ORGANIZADOR_DE_HIERRO in BadgeRules.unlockedBy(organized + played, match(at = start.plusYears(1), organizer = true)))
    }

    @Test
    fun companero_de_oro_desde_4_8_y_sin_nota_no_suma() {
        val nine = many(9) { match(at = it, score = 5.0) }
        assertFalse(BadgeKey.COMPANERO_DE_ORO in BadgeRules.unlockedBy(nine, match(at = start.plusDays(20), score = 4.79)))
        assertFalse(BadgeKey.COMPANERO_DE_ORO in BadgeRules.unlockedBy(nine, match(at = start.plusDays(20), score = null)))
        assertTrue(BadgeKey.COMPANERO_DE_ORO in BadgeRules.unlockedBy(nine, match(at = start.plusDays(20), score = 4.8)))
        // Un 4,8 real calculado de notas enteras (5,5,5,5,4) también entra.
        val average = listOf(5, 5, 5, 5, 4).average()
        assertTrue(BadgeKey.COMPANERO_DE_ORO in BadgeRules.unlockedBy(nine, match(at = start.plusDays(20), score = average)))
    }

    @Test
    fun madrugador_a_las_07_59_si_y_a_las_08_00_no() {
        val day = start.toLocalDate()
        assertTrue(BadgeRules.isEarlyBird(match(at = day.atTime(7, 59))))
        assertFalse(BadgeRules.isEarlyBird(match(at = day.atTime(8, 0))))
        val two = many(2) { match(at = it.toLocalDate().atTime(6, 30)) }
        assertFalse(BadgeKey.MADRUGADOR in BadgeRules.unlockedBy(two, match(at = day.plusDays(9).atTime(8, 0))))
        assertTrue(BadgeKey.MADRUGADOR in BadgeRules.unlockedBy(two, match(at = day.plusDays(9).atTime(7, 59))))
    }

    @Test
    fun el_candidato_que_ya_esta_en_el_historial_no_cuenta_dos_veces() {
        val first = match()
        assertTrue(BadgeKey.DEBUT in BadgeRules.unlockedBy(listOf(first), first))
        val two = many(2) { match(at = it.toLocalDate().atTime(6, 30)) }
        assertFalse(BadgeKey.MADRUGADOR in BadgeRules.unlockedBy(two, two.last()))
    }

    @Test
    fun catalogo_de_9_con_claves_cortas_y_unicas() {
        assertEquals(9, BadgeKey.entries.size)
        assertEquals(BadgeKey.entries.size, BadgeKey.entries.map { it.key }.toSet().size)
        assertTrue(BadgeKey.entries.all { it.key.length <= 30 && it.key.matches(Regex("[a-z_]+")) })
        assertEquals(listOf(BadgeKey.COMPANERO_DE_ORO), BadgeKey.entries.filter { it.stage == EvaluationStage.SPORTSMANSHIP })
    }

    // --- perfil de pruebas (GameRules.TESTING) ---

    @Test
    fun con_el_perfil_de_pruebas_salvavidas_es_a_menos_de_2_minutos() {
        val t = GameRules.TESTING
        assertTrue(BadgeRules.isLastMinute(match(postulatedAt = start.minusMinutes(1).minusSeconds(59)), t))
        assertFalse(BadgeRules.isLastMinute(match(postulatedAt = start.minusMinutes(2)), t))
        // Lo que en producción es última hora, en pruebas ya no.
        assertTrue(BadgeRules.isLastMinute(match(postulatedAt = start.minusMinutes(10))))
        assertFalse(BadgeRules.isLastMinute(match(postulatedAt = start.minusMinutes(10)), t))
    }

    @Test
    fun con_el_perfil_de_pruebas_madrugador_cuenta_a_cualquier_hora() {
        val afternoon = match(at = start.toLocalDate().atTime(15, 0))
        assertTrue(BadgeRules.isEarlyBird(afternoon, GameRules.TESTING))
        assertFalse(BadgeRules.isEarlyBird(afternoon))
    }

    @Test
    fun con_el_perfil_de_pruebas_las_metas_bajan_a_2() {
        val t = GameRules.TESTING
        val two = many(2) { match(at = it, ambiente = "Recocha", position = "Arquero", score = 4.9) }
        val earned = BadgeRules.earned(two, t)
        // Recochero, Muro, Compañero de oro y Madrugador (a cualquier hora) se ganan con 2.
        assertTrue(
            earned.containsAll(
                setOf(BadgeKey.DEBUT, BadgeKey.RECOCHERO, BadgeKey.MURO, BadgeKey.COMPANERO_DE_ORO, BadgeKey.MADRUGADOR),
            ),
            "ganadas: $earned",
        )
        // Con uno solo, solo las de meta 1.
        assertEquals(setOf(BadgeKey.DEBUT), BadgeRules.earned(two.take(1), t))
        // En producción, esas mismas 2 no alcanzan para ninguna de meta 10.
        assertEquals(setOf(BadgeKey.DEBUT), BadgeRules.earned(two))
        // unlockedBy con el perfil: el 2.º partido desbloquea las de meta 2.
        assertTrue(BadgeKey.RECOCHERO in BadgeRules.unlockedBy(two.take(1), two[1], t))
    }

    private companion object {
        const val BASE_LAT = 4.65
        const val BASE_LNG = -74.05
    }
}
