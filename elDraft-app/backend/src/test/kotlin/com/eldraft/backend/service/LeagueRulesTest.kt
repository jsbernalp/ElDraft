package com.eldraft.backend.service

import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeagueRulesTest {

    private val t0 = LocalDateTime.of(2026, 11, 30, 10, 0)
    private val prod = GameRules.PRODUCTION

    private fun id(n: Int): UUID = UUID.fromString("00000000-0000-0000-0000-%012d".format(n))

    private fun standing(n: Int, points: Int, lastMinutes: Long? = 0, joinedDays: Long = 0) =
        Standing(id(n), points, lastMinutes?.let { t0.plusMinutes(it) }, t0.minusDays(100).plusDays(joinedDays))

    private fun group(size: Int): List<Standing> =
        LeagueRules.rank((1..size).map { standing(it, points = 100 - it) })

    // --- Celdas ---

    @Test
    fun la_celda_es_floor_de_lat_y_lng_entre_0_045() {
        assertEquals("0:0", LeagueRules.cellOf(0.0, 0.0))
        assertEquals("0:0", LeagueRules.cellOf(0.044, 0.044))
        assertEquals("1:1", LeagueRules.cellOf(0.045, 0.045))
        assertEquals("2:100", LeagueRules.cellOf(0.09, 4.5))
    }

    @Test
    fun con_coordenadas_negativas_la_celda_redondea_hacia_abajo() {
        assertEquals("-1:-1", LeagueRules.cellOf(-0.0001, -0.0001))
        assertEquals("-1:-1", LeagueRules.cellOf(-0.045, -0.045))
        assertEquals("-2:-2", LeagueRules.cellOf(-0.0451, -0.0451))
        // Plaza de Bolívar, Tunja (5.5353, -73.3678).
        assertEquals("123:-1631", LeagueRules.cellOf(5.5353, -73.3678))
    }

    @Test
    fun los_bordes_de_una_celda_contienen_sus_puntos_y_el_borde_inferior_es_suyo() {
        val key = LeagueRules.cellOf(5.5353, -73.3678)
        val box = LeagueRules.cellBounds(key)!!
        assertEquals(GeoBox(minLat = 5.535, maxLat = 5.58, minLng = -73.395, maxLng = -73.35), box)
        assertTrue(box.contains(5.5353, -73.3678))
        assertEquals(key, LeagueRules.cellOf(box.minLat, box.minLng))
        assertEquals("124:-1630", LeagueRules.cellOf(box.maxLat, box.maxLng))
    }

    @Test
    fun una_clave_mal_formada_no_tiene_bordes() {
        assertNull(LeagueRules.cellBounds("1"))
        assertNull(LeagueRules.cellBounds("a:b"))
        assertNull(LeagueRules.cellBounds("1:2:3"))
    }

    @Test
    fun el_area_de_produccion_es_tunja_y_en_pruebas_no_hay_limite() {
        val area = prod.leagueArea
        assertTrue(LeagueRules.inArea(5.5353, -73.3678, area)) // Plaza de Bolívar de Tunja
        assertTrue(LeagueRules.inArea(5.5523, -73.3489, area)) // Estadio La Independencia
        assertTrue(LeagueRules.inArea(5.5555, -73.3570, area)) // UPTC / norte
        assertFalse(LeagueRules.inArea(4.5981, -74.0760, area)) // Bogotá
        assertFalse(LeagueRules.inArea(6.2442, -75.5812, area)) // Medellín
        assertFalse(LeagueRules.inArea(5.8268, -73.0338, area)) // Duitama
        assertTrue(LeagueRules.inArea(6.2442, -75.5812, GameRules.TESTING.leagueArea))
    }

    // --- Zona del jugador ---

    @Test
    fun la_zona_es_la_celda_mas_repetida() {
        val matches = listOf(
            PointMatch(4.60, -74.08, t0),
            PointMatch(4.60, -74.08, t0.plusDays(1)),
            PointMatch(4.70, -74.05, t0.plusDays(2)),
        )
        assertEquals(LeagueRules.cellOf(4.60, -74.08), LeagueRules.homeZone(matches))
    }

    @Test
    fun en_empate_gana_la_celda_del_partido_mas_reciente() {
        val a = PointMatch(4.60, -74.08, t0)
        val b = PointMatch(4.70, -74.05, t0.plusDays(1))
        val a2 = PointMatch(4.601, -74.081, t0.plusDays(2))
        val b2 = PointMatch(4.701, -74.051, t0.plusDays(3))
        assertEquals(LeagueRules.cellOf(4.70, -74.05), LeagueRules.homeZone(listOf(a, b, a2, b2)))
        assertEquals(LeagueRules.cellOf(4.70, -74.05), LeagueRules.homeZone(listOf(b2, a2, b, a)))
        assertEquals(LeagueRules.cellOf(4.60, -74.08), LeagueRules.homeZone(listOf(a, b, a2)))
    }

    @Test
    fun sin_partidos_no_hay_zona() {
        assertNull(LeagueRules.homeZone(emptyList()))
    }

    @Test
    fun la_ventana_de_la_zona_es_de_8_semanas() {
        assertEquals(t0.minusWeeks(8), LeagueRules.zoneWindowStart(t0))
    }

    // --- Nombre de la zona ---

    @Test
    fun el_nombre_es_el_primer_tramo_de_la_direccion_de_la_cancha_con_mas_partidos() {
        val matches = listOf(
            PointMatch(4.6000, -74.0800, t0, "Cancha El Campín, Teusaquillo, Bogotá"),
            PointMatch(4.6300, -74.0600, t0.plusDays(1), "Parque Simón Bolívar, Bogotá"),
            PointMatch(4.6301, -74.0601, t0.plusDays(2), "otra dirección"),
        )
        assertEquals("Parque Simón Bolívar", LeagueRules.zoneName(matches))
    }

    @Test
    fun el_nombre_sin_comas_se_recorta_a_40_caracteres() {
        val long = "  Polideportivo Municipal del Barrio Las Américas Occidental  "
        val name = LeagueRules.zoneName(listOf(PointMatch(4.6, -74.08, t0, long)))!!
        assertEquals("Polideportivo Municipal del Barrio Las A", name)
        assertEquals(40, name.length)
    }

    @Test
    fun si_la_primera_direccion_de_la_cancha_es_nula_usa_la_siguiente() {
        val matches = listOf(
            PointMatch(4.6000, -74.0800, t0, null),
            PointMatch(4.6001, -74.0801, t0.plusDays(1), "  "),
            PointMatch(4.6002, -74.0802, t0.plusDays(2), "Cancha Sintética 7, Kennedy"),
        )
        assertEquals("Cancha Sintética 7", LeagueRules.zoneName(matches))
    }

    @Test
    fun sin_direccion_o_sin_partidos_no_hay_nombre() {
        assertNull(LeagueRules.zoneName(emptyList()))
        assertNull(LeagueRules.zoneName(listOf(PointMatch(4.6, -74.08, t0, null))))
        assertNull(LeagueRules.zoneName(listOf(PointMatch(4.6, -74.08, t0, ", Bogotá"))))
    }

    @Test
    fun en_empate_de_canchas_gana_la_que_se_estreno_antes() {
        val matches = listOf(
            PointMatch(4.6300, -74.0600, t0.plusDays(1), "Segunda"),
            PointMatch(4.6000, -74.0800, t0, "Primera"),
        )
        assertEquals("Primera", LeagueRules.zoneName(matches))
    }

    // --- Ranking ---

    @Test
    fun mas_puntos_va_primero() {
        val ranked = LeagueRules.rank(listOf(standing(1, 10), standing(2, 30), standing(3, 20)))
        assertEquals(listOf(id(2), id(3), id(1)), ranked.map { it.playerId })
    }

    @Test
    fun a_igual_puntaje_gana_quien_llego_antes_a_su_total() {
        val ranked = LeagueRules.rank(listOf(standing(1, 20, lastMinutes = 90), standing(2, 20, lastMinutes = 30)))
        assertEquals(listOf(id(2), id(1)), ranked.map { it.playerId })
    }

    @Test
    fun a_igual_puntaje_y_hora_gana_quien_entro_antes_a_la_liga() {
        val ranked = LeagueRules.rank(listOf(standing(1, 20, joinedDays = 5), standing(2, 20, joinedDays = 1)))
        assertEquals(listOf(id(2), id(1)), ranked.map { it.playerId })
    }

    @Test
    fun con_todo_igual_desempata_el_id() {
        val ranked = LeagueRules.rank(listOf(standing(2, 0, lastMinutes = null), standing(1, 0, lastMinutes = null)))
        assertEquals(listOf(id(1), id(2)), ranked.map { it.playerId })
    }

    // --- Cierre ---

    @Test
    fun grupo_de_6_en_plata_suben_3_queda_1_bajan_2() {
        val results = LeagueRules.close(group(6), LeagueDivision.SILVER, prod)
        assertEquals(
            listOf(
                LeagueOutcome.PROMOTED, LeagueOutcome.PROMOTED, LeagueOutcome.PROMOTED,
                LeagueOutcome.STAYED, LeagueOutcome.DEMOTED, LeagueOutcome.DEMOTED,
            ),
            results.map { it.outcome },
        )
        assertEquals(
            listOf(
                LeagueDivision.GOLD, LeagueDivision.GOLD, LeagueDivision.GOLD,
                LeagueDivision.SILVER, LeagueDivision.BRONZE, LeagueDivision.BRONZE,
            ),
            results.map { it.divisionAfter },
        )
        assertEquals((1..6).toList(), results.map { it.position })
        assertEquals((1..6).map { id(it) }, results.map { it.playerId })
    }

    @Test
    fun en_bronce_nadie_baja() {
        val results = LeagueRules.close(group(8), LeagueDivision.BRONZE, prod)
        assertEquals(3, results.count { it.outcome == LeagueOutcome.PROMOTED })
        assertEquals(0, results.count { it.outcome == LeagueOutcome.DEMOTED })
        assertTrue(results.drop(3).all { it.divisionAfter == LeagueDivision.BRONZE })
    }

    @Test
    fun en_diamante_nadie_sube() {
        val results = LeagueRules.close(group(8), LeagueDivision.DIAMOND, prod)
        assertEquals(0, results.count { it.outcome == LeagueOutcome.PROMOTED })
        assertEquals(listOf(id(7), id(8)), results.filter { it.outcome == LeagueOutcome.DEMOTED }.map { it.playerId })
        assertTrue(results.filter { it.outcome == LeagueOutcome.DEMOTED }.all { it.divisionAfter == LeagueDivision.PLATINUM })
        assertTrue(results.take(6).all { it.divisionAfter == LeagueDivision.DIAMOND })
    }

    @Test
    fun con_5_miembros_en_produccion_todos_quedan_void_sin_moverse() {
        val results = LeagueRules.close(group(5), LeagueDivision.GOLD, prod)
        assertEquals(5, results.size)
        assertTrue(results.all { it.outcome == LeagueOutcome.VOID && it.divisionAfter == LeagueDivision.GOLD })
    }

    @Test
    fun en_pruebas_un_grupo_de_2_ya_cuenta_y_uno_sube_y_otro_baja() {
        val results = LeagueRules.close(group(2), LeagueDivision.SILVER, GameRules.TESTING)
        assertEquals(listOf(LeagueOutcome.PROMOTED, LeagueOutcome.DEMOTED), results.map { it.outcome })
        assertEquals(LeagueOutcome.VOID, LeagueRules.close(group(1), LeagueDivision.SILVER, GameRules.TESTING).single().outcome)
    }

    // --- Divisiones ---

    @Test
    fun las_divisiones_suben_y_bajan_sin_salirse_de_los_extremos() {
        assertEquals(LeagueDivision.SILVER, LeagueDivision.BRONZE.up())
        assertEquals(LeagueDivision.BRONZE, LeagueDivision.BRONZE.down())
        assertEquals(LeagueDivision.DIAMOND, LeagueDivision.DIAMOND.up())
        assertEquals(LeagueDivision.PLATINUM, LeagueDivision.DIAMOND.down())
        assertEquals(listOf("bronze", "silver", "gold", "platinum", "diamond"), LeagueDivision.entries.map { it.key })
        LeagueDivision.entries.forEach { assertEquals(it, LeagueDivision.fromKey(it.key)) }
        LeagueOutcome.entries.forEach { assertEquals(it, LeagueOutcome.fromKey(it.key)) }
        assertNull(LeagueDivision.fromKey("wood"))
    }
}
